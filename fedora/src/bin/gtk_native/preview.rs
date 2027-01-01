// Native image decoding / metadata presentation. Bounded regular-file reads,
// two worker threads; no GTK widget access from workers and no HTML execution.
use super::{P,c,path_c};
use std::{ffi::{c_char,c_void,CStr},fs::OpenOptions,io::Read,path::{Path,PathBuf},
 os::unix::fs::{OpenOptionsExt,MetadataExt},sync::{Arc,Mutex,OnceLock,mpsc},thread,ptr};
#[link(name="gdk_pixbuf-2.0")]
unsafe extern "C"{
 fn gdk_pixbuf_loader_new_with_type(kind:*const c_char,error:*mut P)->P;
 fn gdk_pixbuf_loader_set_size(loader:P,w:i32,h:i32);
 fn gdk_pixbuf_loader_write(loader:P,data:*const u8,n:usize,error:*mut P)->i32;
 fn gdk_pixbuf_loader_close(loader:P,error:*mut P)->i32;
 fn gdk_pixbuf_loader_get_pixbuf(loader:P)->P;
 fn gdk_pixbuf_apply_embedded_orientation(p:P)->P;
 fn gdk_pixbuf_get_width(p:P)->i32;
 fn gdk_pixbuf_get_height(p:P)->i32;
 fn gdk_pixbuf_get_rowstride(p:P)->i32;
 fn gdk_pixbuf_get_n_channels(p:P)->i32;
 fn gdk_pixbuf_get_pixels_with_length(p:P,len:*mut u32)->*const u8;
 fn gdk_pixbuf_new_from_bytes(bytes:P,space:i32,alpha:i32,bits:i32,w:i32,h:i32,stride:i32)->P;
}
#[link(name="libgtk-4.so.1",kind="dylib",modifiers="+verbatim")]
unsafe extern "C"{
 fn gdk_texture_new_for_pixbuf(pix:P)->P;
 fn gtk_image_set_from_paintable(image:P,paintable:P);
}
#[link(name="glib-2.0")]
unsafe extern "C"{
 fn g_bytes_new(data:*const c_void,len:usize)->P;
 fn g_bytes_unref(bytes:P);
}
const LIMIT:u64=16*1024*1024;
#[derive(Clone)]struct Raster{w:i32,h:i32,rgba:Vec<u8>}
#[derive(Clone,Default)]pub struct Preview{raster:Option<Raster>,pub version:Option<String>}
impl Preview{pub fn has_image(&self)->bool{self.raster.is_some()}}
pub struct Job{pub generation:u64,pub path:PathBuf,pub kind:String}
pub struct ResultItem{pub generation:u64,pub path:PathBuf,pub preview:Preview}
pub fn workers()->(mpsc::SyncSender<Job>,mpsc::Receiver<ResultItem>){
 let(tx,rx)=mpsc::sync_channel::<Job>(24);let rx=Arc::new(Mutex::new(rx));let(out_rx,out)=mpsc::channel();
 for _ in 0..2{let rx=Arc::clone(&rx);let out_rx=out_rx.clone();thread::spawn(move||loop{let job=match rx.lock().unwrap().recv(){Ok(v)=>v,Err(_)=>break};let preview=calculate(&job.path,&job.kind);if out_rx.send(ResultItem{generation:job.generation,path:job.path,preview}).is_err(){break}});}
 (tx,out)
}
fn stamp(m:&std::fs::Metadata)->(u64,u64,u64,i64,i64,i64,i64){(m.dev(),m.ino(),m.len(),m.mtime(),m.mtime_nsec(),m.ctime(),m.ctime_nsec())}
fn calculate(p:&Path,kind:&str)->Preview{
 let Ok(before)=p.symlink_metadata()else{return Preview::default()};if !before.is_file(){return Preview::default()}
 let ext=p.extension().unwrap_or_default().to_string_lossy().to_lowercase();
 let format=match ext.as_str(){"jpg"|"jpeg"=>Some("jpeg"),"png"=>Some("png"),"webp"=>Some("webp"),"bmp"=>Some("bmp"),"tif"|"tiff"=>Some("tiff"),_=>None};
 let raster=format.and_then(|f|decode(p,f));
 let version=if matches!(kind,"artifacts"|"documents"|"code"){engine_version(p)}else{None};
 if p.symlink_metadata().ok().is_none_or(|after|stamp(&before)!=stamp(&after)){return Preview::default()}
 Preview{raster,version}
}
unsafe extern "C" fn size(loader:P,w:i32,h:i32,p:P){unsafe{
 let accepted=&mut *p.cast::<bool>();
 if w<=0||h<=0||w>8192||h>8192||w as i64*h as i64>24_000_000{*accepted=false;gdk_pixbuf_loader_set_size(loader,1,1);return}
 let scale=(64.0/(w.max(h) as f64)).min(1.0);
 gdk_pixbuf_loader_set_size(loader,(w as f64*scale).round().max(1.0) as i32,(h as f64*scale).round().max(1.0) as i32);
}}
fn decode(p:&Path,kind:&str)->Option<Raster>{
 let mut f=OpenOptions::new().read(true).custom_flags(libc::O_NOFOLLOW|libc::O_NONBLOCK).open(p).ok()?;let before=f.metadata().ok()?;if !before.is_file()||before.len()>LIMIT{return None}
 let mut raw=Vec::new();(&mut f).take(LIMIT+1).read_to_end(&mut raw).ok()?;if raw.len() as u64>LIMIT||stamp(&before)!=stamp(&f.metadata().ok()?){return None}
 unsafe{
 let loader=gdk_pixbuf_loader_new_with_type(c(kind).as_ptr(),ptr::null_mut());if loader.is_null(){return None}
 let mut accepted=true;super::connect(loader,"size-prepared",size as P,(&mut accepted as *mut bool).cast());
 let written=gdk_pixbuf_loader_write(loader,raw.as_ptr(),raw.len(),ptr::null_mut())!=0;
 let closed=gdk_pixbuf_loader_close(loader,ptr::null_mut())!=0;
 let result=(||{if !written||!closed||!accepted{return None}
 let pix=gdk_pixbuf_loader_get_pixbuf(loader);if pix.is_null(){return None}
 let oriented=gdk_pixbuf_apply_embedded_orientation(pix);if oriented.is_null(){return None}
 let result=(||{
 let w=gdk_pixbuf_get_width(oriented);let h=gdk_pixbuf_get_height(oriented);let stride=gdk_pixbuf_get_rowstride(oriented);let channels=gdk_pixbuf_get_n_channels(oriented);
 if w<=0||h<=0||w>64||h>64||!matches!(channels,3|4)||stride<w*channels{return None}
 let mut n=0;let data=gdk_pixbuf_get_pixels_with_length(oriented,&mut n);if data.is_null(){return None}let b=std::slice::from_raw_parts(data,n as usize);
 let mut rgba=Vec::with_capacity((w*h*4) as usize);for y in 0..h{for x in 0..w{let i=(y*stride+x*channels) as usize;let rgb=b.get(i..i+3)?;rgba.extend(rgb);rgba.push(if channels==4{*b.get(i+3)?}else{255});}}
 Some(Raster{w,h,rgba})
 })();super::g_object_unref(oriented);result
 })();super::g_object_unref(loader);result
 }
}
pub fn apply(p:&Preview,img:P,badge:P){unsafe{
 if let Some(r)=&p.raster{let bytes=g_bytes_new(r.rgba.as_ptr().cast(),r.rgba.len());let pix=gdk_pixbuf_new_from_bytes(bytes,0,1,8,r.w,r.h,r.w*4);g_bytes_unref(bytes);if !pix.is_null(){let texture=gdk_texture_new_for_pixbuf(pix);super::g_object_unref(pix);if !texture.is_null(){gtk_image_set_from_paintable(img,texture);super::gtk_image_set_pixel_size(img,40);super::g_object_unref(texture)}}}
 if let Some(v)=&p.version{super::gtk_label_set_text(badge,c(v).as_ptr());super::gtk_widget_set_tooltip_text(badge,c("Заявленная версия · подпись не проверена").as_ptr());super::gtk_widget_set_visible(badge,1)}
}}
struct Engine{inspect:unsafe extern "C" fn(*const c_char,usize)->*mut c_char,free:unsafe extern "C" fn(*mut c_char)}
static ENGINE:OnceLock<Option<Engine>>=OnceLock::new();
fn load_engine()->Option<Engine>{
 let path=std::env::var_os("NOTAI_FILES_PROVENANCE_LIB").map(PathBuf::from).or_else(||std::env::current_exe().ok()?.parent().map(|p|p.join("libabyss_provenance_core.so")))?;
 let path=path_c(&path)?;
 unsafe{
 let lib=libc::dlopen(path.as_ptr(),libc::RTLD_LOCAL|libc::RTLD_NOW);if lib.is_null(){return None}
 let v=libc::dlsym(lib,c("abyss_provenance_abi_version").as_ptr());let inspect=libc::dlsym(lib,c("abyss_provenance_inspect_json").as_ptr());let free=libc::dlsym(lib,c("abyss_provenance_free_json").as_ptr());
 if v.is_null()||inspect.is_null()||free.is_null(){libc::dlclose(lib);return None}
 let version:unsafe extern "C" fn()->u32=std::mem::transmute(v);if version()!=1{libc::dlclose(lib);return None}
 // Keep the library resident for the lifetime of function pointers.
 Some(Engine{inspect:std::mem::transmute::<P,unsafe extern "C" fn(*const c_char,usize)->*mut c_char>(inspect),free:std::mem::transmute::<P,unsafe extern "C" fn(*mut c_char)>(free)})
 }
}
fn engine_version(path:&Path)->Option<String>{
 let engine=ENGINE.get_or_init(load_engine).as_ref()?;let path=path_c(path)?;unsafe{
 let result=(engine.inspect)(path.as_ptr(),path.as_bytes().len());if result.is_null(){return None}
 let parsed=serde_json::from_slice::<serde_json::Value>(CStr::from_ptr(result).to_bytes());(engine.free)(result);
 let parsed=parsed.ok()?;if parsed["ok"]!=true{return None}
 let v=parsed["result"]["fields"]["version"].as_str()?.to_owned();if v.is_empty()||v.len()>64||v.chars().any(char::is_control){None}else{Some(v)}
 }}

// An explicit selected-file verification uses the already pinned Rust CLI.
// No trust claim without an explicitly anchored key (not yet exposed here).
pub fn inspect_selected(path:&Path)->std::io::Result<String>{
 use std::{fs,io::Write,os::unix::fs::DirBuilderExt,process::Command,time::{SystemTime,UNIX_EPOCH}};
 let m=path.symlink_metadata()?;if !m.is_file()||m.len()>350*1024*1024{return Err(std::io::Error::other("Недопустимый файл или превышен лимит 350 МиБ"))}
 let binary=std::env::var_os("NOTAI_FILES_PROVENANCE_CLI").map(PathBuf::from).or_else(||std::env::current_exe().ok()?.parent().map(|p|p.join("abyss-provenance-core"))).ok_or_else(||std::io::Error::other("Движок не найден"))?;
 if !binary.is_file(){return Err(std::io::Error::other("Движок не найден"))}
 let mut lines=vec!["Локальная проверка. Публичный ключ не закреплён: авторство не доказано.".to_owned()];
 if let Some(v)=engine_version(path){lines.push(format!("Заявленная версия: {v}"))}
 let tmp=std::env::temp_dir().join(format!("notai-provenance-{}-{}",std::process::id(),SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_nanos()));fs::DirBuilder::new().mode(0o700).create(&tmp)?;
 struct Guard(PathBuf);impl Drop for Guard{fn drop(&mut self){let _=fs::remove_dir_all(&self.0);}}let _guard=Guard(tmp.clone());
 fn verify(binary:&Path,args:&[&std::ffi::OsStr])->String{
  let out=Command::new("timeout").args(["--kill-after=2s","20s"]).arg(binary).arg("verify").args(args).output();
  let Ok(out)=out else{return "Движок недоступен".into()};
  if !out.status.success(){let msg=String::from_utf8_lossy(&out.stderr).to_lowercase();if msg.contains("missing html carrier")||msg.contains("no png passport"){return "Нет встроенного паспорта".into()}if msg.contains("subject hash mismatch"){return "Хеш источника не совпал".into()}if msg.contains("signature invalid")||msg.contains("key identity mismatch"){return "Подпись недействительна".into()}if out.status.code()==Some(124){return "Истёк лимит проверки".into()}return "Паспорт не подтверждён".into()}
  if let Ok(v)=serde_json::from_slice::<serde_json::Value>(&out.stdout){if v["signature"]=="valid"&&v["source_verified"]==true{return "Подпись и хеш совпали · ключ не закреплён".into()}}
  "Паспорт не подтверждён".into()
 }
 for (i,suffix) in [".passport.json",".provenance.json",".artifact.json",".signed.json"].iter().enumerate(){
  let Some(name)=path.file_name()else{continue};let mut n=name.to_os_string();n.push(suffix);let side=path.with_file_name(n);
  let Ok(side_before)=side.symlink_metadata()else{continue};if !side_before.is_file()||side_before.len()>4*1024*1024{lines.push(format!("{suffix}: небезопасный файл или превышен лимит"));continue}
  let mut f=OpenOptions::new().read(true).custom_flags(libc::O_NOFOLLOW|libc::O_NONBLOCK).open(&side)?;let mut b=vec![];(&mut f).take(4*1024*1024+1).read_to_end(&mut b)?;
  if b.len()>4*1024*1024||stamp(&side_before)!=stamp(&f.metadata()?){lines.push(format!("{suffix}: источник изменился"));continue}
  let Ok(v)=serde_json::from_slice::<serde_json::Value>(&b)else{lines.push(format!("{suffix}: некорректный паспорт"));continue};if v["schema"]!="abyss.signed-passport/1"{continue}
  if v.get("entry").is_some()&&v["entry"].as_str()!=name.to_str(){lines.push(format!("{suffix}: другой артефакт"));continue}
  let cp=tmp.join(format!("envelope-{i}"));let mut ff=OpenOptions::new().write(true).create_new(true).mode(0o600).open(&cp)?;ff.write_all(&b)?;drop(ff);
  let result=verify(&binary,&[cp.as_os_str(),std::ffi::OsStr::new("--source"),path.as_os_str()]);if side.symlink_metadata().ok().is_none_or(|after|stamp(&side_before)!=stamp(&after)){lines.push(format!("{suffix}: источник изменился"))}else{lines.push(format!("{suffix}: {result}"))}
 }
 if matches!(path.extension().and_then(|x|x.to_str()).unwrap_or("").to_ascii_lowercase().as_str(),"html"|"png"){lines.push(format!("Встроенный паспорт: {}",verify(&binary,&[path.as_os_str(),std::ffi::OsStr::new("--embedded")])))}
 if path.symlink_metadata().ok().is_none_or(|after|stamp(&m)!=stamp(&after)){return Err(std::io::Error::other("Источник изменился при проверке"))}
 Ok(lines.join("\n"))
}
