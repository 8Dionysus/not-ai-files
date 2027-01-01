//! Descriptor-relative recursive directory copying. Never deletes source data.
use super::{file_stamp,unique_temp};
use rustix::fs::{open,openat,mkdirat,unlinkat,renameat_with,statat,AtFlags,OFlags,RenameFlags,Mode,Dir};
use std::{fs,io::{self,Read},path::{Path,Component}};

const DIR_FLAGS:OFlags=OFlags::DIRECTORY.union(OFlags::RDONLY).union(OFlags::NOFOLLOW).union(OFlags::CLOEXEC);
pub(super) const FILE_FLAGS:OFlags=OFlags::RDONLY.union(OFlags::NOFOLLOW).union(OFlags::NONBLOCK).union(OFlags::CLOEXEC);
const MAX_DEPTH:usize=128;

pub(super) fn open_dir(path:&Path)->io::Result<fs::File>{
 let mut fd=fs::File::from(open(if path.is_absolute(){"/"}else{"."},DIR_FLAGS,Mode::empty())?);
 for c in path.components(){match c{
  Component::RootDir|Component::CurDir=>{},
  Component::Normal(n)=>fd=fs::File::from(openat(&fd,n,DIR_FLAGS,Mode::empty())?),
  _=>return Err(io::Error::other("Путь с переходом к родителю не поддерживается"))
 }}
 Ok(fd)
}
fn identity(m:&fs::Metadata)->(u64,u64){use std::os::unix::fs::MetadataExt;(m.dev(),m.ino())}
fn check_outside(source:&fs::File,parent:&fs::File)->io::Result<()>{
 let id=identity(&source.metadata()?);let mut cur=parent.try_clone()?;
 loop{
  let here=identity(&cur.metadata()?);
  if here==id{return Err(io::Error::other("Нельзя копировать папку внутрь самой себя"))}
  let up=fs::File::from(openat(&cur,"..",DIR_FLAGS,Mode::empty())?);
  if identity(&up.metadata()?)==here{return Ok(())}cur=up;
 }
}
fn fill(src:&fs::File,dst:&fs::File,root_dev:u64,depth:usize)->io::Result<()>{
 use std::os::unix::fs::MetadataExt;
 if depth>MAX_DEPTH{return Err(io::Error::other("Слишком глубокая вложенность папок"))}
 let before=src.metadata()?;
 if before.dev()!=root_dev{return Err(io::Error::other("Вложенные точки монтирования не копируются"))}
 for entry in Dir::read_from(src)?{
  let entry=entry?;let name=entry.file_name();
  if matches!(name.to_bytes(),b"."|b".."){continue}
  // O_NOFOLLOW rejects symlinks; NONBLOCK prevents a FIFO from blocking.
  // Inspect type before opening, then verify the actual opened inode.
  let st=statat(src,name,AtFlags::SYMLINK_NOFOLLOW)?;
  let kind=st.st_mode & libc::S_IFMT;
  if kind!=libc::S_IFREG && kind!=libc::S_IFDIR{return Err(io::Error::other("Ссылки и специальные файлы не копируются"))}
  let mut input=fs::File::from(openat(src,name,if kind==libc::S_IFDIR{DIR_FLAGS}else{FILE_FLAGS},Mode::empty())?);
  let meta=input.metadata()?;
  if meta.dev()!=root_dev||meta.ino()!=st.st_ino as u64||meta.dev()!=st.st_dev as u64{return Err(io::Error::other("Исходный объект изменился"))}
  if meta.is_dir(){
   mkdirat(dst,name,Mode::from_raw_mode(0o700))?;
   let target=fs::File::from(openat(dst,name,DIR_FLAGS,Mode::empty())?);
   fill(&input,&target,root_dev,depth+1)?;
  }else if meta.is_file(){
   let mut target=fs::File::from(openat(dst,name,OFlags::WRONLY|OFlags::CREATE|OFlags::EXCL|OFlags::NOFOLLOW|OFlags::CLOEXEC,Mode::from_raw_mode(0o600))?);
   let n=io::copy(&mut (&mut input).take(meta.len()),&mut target)?;
   if n!=meta.len()||file_stamp(&meta)!=file_stamp(&input.metadata()?){return Err(io::Error::other("Исходный файл изменился"))}
   target.sync_all()?;
  }else{return Err(io::Error::other("Исходный объект изменился"))}
 }
 if file_stamp(&before)!=file_stamp(&src.metadata()?){return Err(io::Error::other("Исходная папка изменилась"))}
 rustix::fs::fsync(dst)?;Ok(())
}
// The staging namespace consists only of objects we created, in a mode-0700
// directory. Cleanup never follows symlinks and never traverses other devices.
fn empty_stage(dir:&fs::File,dev:u64,depth:usize)->io::Result<()>{
 use std::os::unix::fs::MetadataExt;
 if depth>MAX_DEPTH+1{return Err(io::Error::other("Временная папка слишком глубока"))}
 for entry in Dir::read_from(dir)?{
  let entry=entry?;let name=entry.file_name();
  if matches!(name.to_bytes(),b"."|b".."){continue}
  let st=statat(dir,name,AtFlags::SYMLINK_NOFOLLOW)?;
  if st.st_dev as u64!=dev{return Err(io::Error::other("Временная папка изменилась"))}
  if st.st_mode & libc::S_IFMT==libc::S_IFDIR{
   let child=fs::File::from(openat(dir,name,DIR_FLAGS,Mode::empty())?);
   if child.metadata()?.ino()!=st.st_ino as u64{return Err(io::Error::other("Временная папка изменилась"))}
   empty_stage(&child,dev,depth+1)?;unlinkat(dir,name,AtFlags::REMOVEDIR)?;
  }else{unlinkat(dir,name,AtFlags::empty())?;}
 }Ok(())
}
pub(super) fn copy_tree(source:&fs::File,parent:&fs::File,dest:&std::ffi::OsStr)->io::Result<()>{
 use std::os::unix::fs::MetadataExt;
 check_outside(source,parent)?;
 match statat(parent,dest,AtFlags::SYMLINK_NOFOLLOW){Ok(_)=>return Err(io::Error::from(io::ErrorKind::AlreadyExists)),Err(e) if e.raw_os_error()==libc::ENOENT=>{},Err(e)=>return Err(e.into())}
 let temp=unique_temp(".notai-tree");mkdirat(parent,temp.as_str(),Mode::from_raw_mode(0o700))?;
 let stage=fs::File::from(openat(parent,temp.as_str(),DIR_FLAGS,Mode::empty())?);
 let m=stage.metadata()?;
 // No fallback that makes a partially copied directory visible under its final name.
 let result=(||{
  fill(source,&stage,source.metadata()?.dev(),0)?;
  let st=statat(parent,temp.as_str(),AtFlags::SYMLINK_NOFOLLOW)?;
  if (st.st_dev as u64,st.st_ino as u64)!=identity(&m){return Err(io::Error::other("Временная папка изменилась"))}
  renameat_with(parent,temp.as_str(),parent,dest,RenameFlags::NOREPLACE)?;
  Ok(())
 })();
 if let Err(err)=result{
  let cleanup=(||->io::Result<()>{
   let st=statat(parent,temp.as_str(),AtFlags::SYMLINK_NOFOLLOW)?;
   if (st.st_dev as u64,st.st_ino as u64)!=identity(&m){return Err(io::Error::other("Временная папка изменилась"))}
   empty_stage(&stage,m.dev(),0)?;unlinkat(parent,temp.as_str(),AtFlags::REMOVEDIR)?;Ok(())
  })();
  return match cleanup{Ok(())=>Err(err),Err(_)=>Err(io::Error::other(format!("{err}; временная копия сохранена как {temp}")))};
 }
 rustix::fs::fsync(parent).map_err(|e|io::Error::other(format!("Копия создана, синхронизация папки не подтверждена: {e}")))
}
