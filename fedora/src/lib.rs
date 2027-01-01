use anyhow::{Context,Result,bail};
use serde::{Serialize,Deserialize};
use serde_json::json;
use std::{env,fs,path::{Path,PathBuf},os::unix::{ffi::OsStrExt,fs::{PermissionsExt,DirBuilderExt,OpenOptionsExt}},time::{UNIX_EPOCH,Instant}};
use rusqlite::{Connection,params};
use walkdir::WalkDir;

#[derive(Clone,Debug,Serialize,Deserialize)]
pub struct Entry{ pub name:String,pub path_hex:String,pub parent:String,pub kind:String,pub bytes:u64,pub modified:u64,pub is_dir:bool,pub is_symlink:bool }
pub fn category(p:&Path)->&'static str{
 let e=p.extension().unwrap_or_default().to_string_lossy().to_ascii_lowercase();
 match e.as_str(){
 "jpg"|"jpeg"|"png"|"webp"|"gif"|"heic"|"bmp"|"tif"|"tiff"|"avif"|"svg"=>"images",
 "mp4"|"mkv"|"webm"|"mov"|"avi"|"m4v"=>"videos",
 "mp3"|"flac"|"ogg"|"opus"|"aac"|"wav"|"m4a"=>"music",
 "zip"|"7z"|"rar"|"tar"|"gz"|"bz2"|"xz"|"zst"=>"archives",
 "apk"|"apks"|"xapk"=>"apk",
 "html"|"htm"|"glb"|"gltf"|"obj"|"stl"|"usdz"|"blend"=>"artifacts",
 "pdf"|"txt"|"md"|"doc"|"docx"|"odt"|"rtf"|"epub"|"xlsx"|"ods"|"pptx"|"odp"|"csv"=>"documents",
 "rs"|"py"|"kt"|"java"|"cpp"|"c"|"h"|"js"|"ts"|"json"|"yaml"|"yml"|"toml"|"sh"|"xml"=>"code",
 _=>"other"}
}
pub fn hex(p:&Path)->String{p.as_os_str().as_bytes().iter().map(|x|format!("{x:02x}")).collect()}
pub fn make(p:&Path)->Option<Entry>{
 let m=fs::symlink_metadata(p).ok()?;let is_dir=m.is_dir();let sym=m.file_type().is_symlink();
 Some(Entry{name:p.file_name()?.to_string_lossy().into(),path_hex:hex(p),parent:p.parent()?.to_string_lossy().into(),kind:if is_dir{"folders".into()}else if sym{"links".into()}else{category(p).into()},bytes:if is_dir{0}else{m.len()},modified:m.modified().ok().and_then(|t|t.duration_since(UNIX_EPOCH).ok()).map(|x|x.as_secs()).unwrap_or(0),is_dir,is_symlink:sym})
}
pub fn sorted(rows:&mut [Entry],sort:&str){rows.sort_by(|a,b|b.is_dir.cmp(&a.is_dir).then_with(||match sort{
 "name"=>a.name.to_lowercase().cmp(&b.name.to_lowercase()),
 "type"=>a.kind.cmp(&b.kind).then_with(||a.name.to_lowercase().cmp(&b.name.to_lowercase())),
 _=>b.modified.cmp(&a.modified).then_with(||a.name.to_lowercase().cmp(&b.name.to_lowercase()))}))}
pub fn list(p:&Path,hidden:bool)->Result<Vec<Entry>>{let p=p.canonicalize()?;if !p.is_dir(){bail!("not a directory")}let mut rows=vec![];for item in fs::read_dir(&p)?{let item=item?;if !hidden&&item.file_name().as_bytes().starts_with(b"."){continue}if let Some(row)=make(&item.path()){rows.push(row)}}Ok(rows)}
pub fn state()->PathBuf{env::var_os("NOTAI_FILES_STATE").map(PathBuf::from).unwrap_or_else(||env::var_os("XDG_DATA_HOME").map(PathBuf::from).unwrap_or_else(||PathBuf::from(env::var_os("HOME").unwrap_or_default()).join(".local/share")).join("notai-files"))}
fn db()->Result<Connection>{
 let dir=state();fs::DirBuilder::new().recursive(true).mode(0o700).create(&dir)?;if fs::symlink_metadata(&dir)?.file_type().is_symlink(){bail!("invalid state directory")}fs::set_permissions(&dir,fs::Permissions::from_mode(0o700))?;
 let file=dir.join("index.sqlite");if !file.exists(){let _=fs::OpenOptions::new().write(true).create_new(true).mode(0o600).open(&file);}if fs::symlink_metadata(&file)?.file_type().is_symlink(){bail!("invalid index path")}
 let c=Connection::open(&file)?;c.busy_timeout(std::time::Duration::from_secs(3))?;c.execute_batch("CREATE TABLE IF NOT EXISTS files (path TEXT PRIMARY KEY, kind TEXT NOT NULL, modified INTEGER NOT NULL, name TEXT NOT NULL, payload TEXT NOT NULL); CREATE INDEX IF NOT EXISTS kinds ON files(kind,modified DESC);")?;Ok(c)
}
pub fn index(roots:&[PathBuf])->Result<serde_json::Value>{
 if roots.is_empty(){bail!("index needs roots")}
 let mut c=db()?;let t=c.transaction()?;t.execute("DELETE FROM files",[])?;
 let mut n=0usize;let mut errors=0usize;let mut capped=false;
 {let mut stmt=t.prepare("INSERT OR REPLACE INTO files VALUES (?1,?2,?3,?4,?5)")?;
 'roots:for root in roots{let root=root.canonicalize()?;if !root.is_dir(){bail!("index root not a directory")}for e in WalkDir::new(&root).follow_links(false).max_depth(8).into_iter().filter_entry(|e|e.depth()==0||(!e.file_name().as_bytes().starts_with(b".")&&!matches!(e.file_name().to_str(),Some("node_modules"|"target"|"build"|"vendor")))){
  let e=match e{Ok(e)=>e,Err(_)=>{errors+=1;continue}};
  if e.file_type().is_file(){if n>=50000{capped=true;break 'roots}if let Some(r)=make(e.path()){stmt.execute(params![r.path_hex,r.kind,r.modified,r.name,serde_json::to_string(&r)?])?;n+=1;}}
 }}}
 t.commit()?;Ok(json!({"indexed_paths":n,"errors":errors,"capped":capped,"max_depth":8}))
}
pub fn query(kind:&str,search:&str)->Result<Vec<Entry>>{
 if !state().join("index.sqlite").exists(){return Ok(vec![])}
 let c=db()?;let mut stmt=c.prepare("SELECT payload FROM files WHERE (?1='all' OR kind=?1) ORDER BY modified DESC")?;
 let mut rows=Vec::new();let search=search.to_lowercase();for r in stmt.query_map(params![kind],|row|row.get::<_,String>(0))?{let e:Entry=serde_json::from_str(&r?)?;if search.is_empty()||e.name.to_lowercase().contains(&search){rows.push(e);if rows.len()>=1000{break}}}Ok(rows)
}
pub fn cli(args:Vec<std::ffi::OsString>)->Result<()>{
 let get=|i:usize|args.get(i).and_then(|x|x.to_str()).unwrap_or("");
 let metrics=abyss_metrics::Metrics::default();let start=Instant::now();
 let data=match get(0){
 "list"=>{let p=PathBuf::from(args.get(1).context("list PATH [sort] [hidden]")?);let mut rows=list(&p,get(3)=="hidden")?;sorted(&mut rows,get(2));json!(rows)},
 "index"=>index(&args[1..].iter().map(PathBuf::from).collect::<Vec<_>>())?,
 "query"=>{let mut rows=query(if get(1).is_empty(){"all"}else{get(1)},get(2))?;sorted(&mut rows,get(3));json!(rows)},
 "metrics"=>json!(metrics.snapshot(Path::new("/"))),
 _=>bail!("(not)AI Files: list PATH [recent|name|type] [hidden]; index ROOT...; query TYPE SEARCH SORT; metrics")
 };metrics.observe("command",start.elapsed());println!("{}",serde_json::to_string(&data)?);Ok(())
}

#[cfg(test)] mod tests{use super::*;#[test]fn categories(){assert_eq!(category(Path::new("scene.GLB")),"artifacts");assert_eq!(category(Path::new("x.HTML")),"artifacts");assert_eq!(category(Path::new("sheet.xlsx")),"documents");assert_eq!(category(Path::new("app.apk")),"apk")}}
