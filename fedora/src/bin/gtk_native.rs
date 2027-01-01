//! Native GTK4 prototype. Small, audited FFI boundary to the installed GTK4 ABI.
//! No Python, no generated XML, no shell invocation, and the file core is linked
//! directly. All GTK objects live on the GLib main thread.
use notai_files::{self as core,Entry};
use serde::{Serialize,Deserialize};
use std::{cell::{Cell,RefCell},ffi::{c_char,c_void,CStr,CString,OsString},
    path::{Path,PathBuf},os::unix::{ffi::{OsStrExt,OsStringExt},fs::{OpenOptionsExt,DirBuilderExt,MetadataExt}},
    fs::{self,OpenOptions},io::{self,Read,Write,Seek,SeekFrom},ptr,thread,sync::mpsc,
    time::{SystemTime,UNIX_EPOCH},collections::{HashMap,HashSet}};
#[path="gtk_native/preview.rs"]mod preview;
#[path="gtk_native/tree_copy.rs"]mod tree_copy;
type P=*mut c_void;
const NONE:P=ptr::null_mut();
const GTK_INVALID:u32=u32::MAX;
#[link(name="libgtk-4.so.1",kind="dylib",modifiers="+verbatim")]
unsafe extern "C"{
 fn gtk_application_new(id:*const c_char,flags:u32)->P;
 fn gtk_application_window_new(app:P)->P;
 fn gtk_window_set_title(win:P,title:*const c_char);
 fn gtk_window_set_default_size(win:P,w:i32,h:i32);
 fn gtk_window_set_child(win:P,child:P);
 fn gtk_window_present(win:P);
 fn gtk_window_destroy(win:P);
 fn gtk_window_set_transient_for(win:P,parent:P);
 fn gtk_window_set_modal(win:P,modal:i32);
 fn gtk_box_new(orientation:i32,spacing:i32)->P;
 fn gtk_box_append(b:P,child:P);
 fn gtk_button_new_with_label(label:*const c_char)->P;
 fn gtk_toggle_button_new_with_label(label:*const c_char)->P;
 fn gtk_toggle_button_get_active(button:P)->i32;
 fn gtk_toggle_button_set_active(button:P,v:i32);
 fn gtk_button_new_from_icon_name(icon:*const c_char)->P;
 fn gtk_label_new(s:*const c_char)->P;
 fn gtk_label_set_text(label:P,s:*const c_char);
 fn gtk_label_set_xalign(label:P,x:f32);
 fn gtk_label_set_ellipsize(label:P,mode:i32);
 fn gtk_entry_new()->P;
 fn gtk_search_entry_new()->P;
 fn gtk_editable_set_text(entry:P,s:*const c_char);
 fn gtk_editable_get_text(entry:P)->*const c_char;
 fn gtk_entry_set_placeholder_text(entry:P,s:*const c_char);
 fn gtk_search_entry_set_placeholder_text(entry:P,s:*const c_char);
 fn gtk_drop_down_new_from_strings(strings:*const *const c_char)->P;
 fn gtk_drop_down_set_selected(drop:P,n:u32);
 fn gtk_drop_down_get_selected(drop:P)->u32;
 fn gtk_paned_new(orient:i32)->P;
 fn gtk_paned_set_start_child(p:P,child:P);
 fn gtk_paned_set_end_child(p:P,child:P);
 fn gtk_paned_set_position(p:P,pos:i32);
 fn gtk_scrolled_window_new()->P;
 fn gtk_scrolled_window_set_child(p:P,child:P);
 fn gtk_widget_set_hexpand(w:P,v:i32);
 fn gtk_widget_set_vexpand(w:P,v:i32);
 fn gtk_widget_set_margin_start(w:P,v:i32);
 fn gtk_widget_set_margin_end(w:P,v:i32);
 fn gtk_widget_set_margin_top(w:P,v:i32);
 fn gtk_widget_set_margin_bottom(w:P,v:i32);
 fn gtk_widget_set_tooltip_text(w:P,s:*const c_char);
 fn gtk_widget_add_css_class(w:P,s:*const c_char);
 fn gtk_widget_set_visible(w:P,v:i32);
 fn gtk_widget_get_first_child(w:P)->P;
 fn gtk_widget_get_parent(w:P)->P;
 fn gtk_widget_pick(w:P,x:f64,y:f64,flags:u32)->P;
 #[cfg(debug_assertions)] fn gtk_widget_compute_point(w:P,target:P,point:*const Point,out:*mut Point)->i32;
 fn gtk_widget_add_controller(w:P,controller:P);
 fn gtk_drag_source_new()->P;
 fn gtk_drag_source_set_actions(source:P,actions:u32);
 fn gtk_drop_target_new(gtype:usize,actions:u32)->P;
 fn gdk_file_list_get_type()->usize;
 fn gdk_file_list_new_from_array(files:*mut P,n:usize)->P;
 fn gdk_file_list_get_files(files:P)->*mut GSList;
 fn gdk_content_provider_new_for_value(value:*const GValue)->P;

 fn gtk_widget_get_next_sibling(w:P)->P;
 fn gtk_widget_get_mapped(w:P)->i32;
 fn gtk_string_list_new(strings:*const *const c_char)->P;
 fn gtk_string_list_splice(model:P,pos:u32,removed:u32,added:*const *const c_char);
 fn gtk_single_selection_new(model:P)->P;
 fn gtk_single_selection_get_selected(selection:P)->u32;
 fn gtk_single_selection_set_selected(selection:P,i:u32);
 fn gtk_single_selection_set_autoselect(selection:P,v:i32);
 fn gtk_single_selection_set_can_unselect(selection:P,v:i32);
 fn gtk_signal_list_item_factory_new()->P;
 fn gtk_list_view_new(model:P,factory:P)->P;
 fn gtk_list_item_set_child(item:P,child:P);
 fn gtk_list_item_get_child(item:P)->P;
 fn gtk_list_item_get_position(item:P)->u32;
 fn gtk_image_new()->P;
 fn gtk_image_set_from_icon_name(img:P,icon:*const c_char);
 fn gtk_image_set_pixel_size(img:P,size:i32);
 fn gtk_dialog_new()->P;
 fn gtk_dialog_add_button(d:P,s:*const c_char,response:i32)->P;
 fn gtk_dialog_get_content_area(d:P)->P;
 fn gtk_label_set_wrap(l:P,v:i32);
 fn gtk_file_chooser_native_new(title:*const c_char,parent:P,action:i32,accept:*const c_char,cancel:*const c_char)->P;
 fn gtk_native_dialog_show(dialog:P);
 fn gtk_native_dialog_destroy(dialog:P);
 fn gtk_file_chooser_get_file(chooser:P)->P;
}
#[link(name="gio-2.0")]
unsafe extern "C"{
 fn g_application_run(app:P,argc:i32,argv:*mut *mut c_char)->i32;
 fn g_application_quit(app:P);
 fn g_list_model_get_n_items(m:P)->u32;
 fn g_file_new_for_path(path:*const c_char)->P;
 fn g_file_get_path(f:P)->*mut c_char;
 fn g_file_is_native(f:P)->i32;
 fn g_file_trash(f:P,cancel:P,error:*mut P)->i32;
 fn g_app_info_launch_default_for_uri(uri:*const c_char,context:P,error:*mut P)->i32;
}
#[link(name="gobject-2.0")]
unsafe extern "C"{
 fn g_object_unref(p:P);
 fn g_value_init(v:*mut GValue,gtype:usize)->*mut GValue;
 fn g_value_set_boxed(v:*mut GValue,boxed:P);
 fn g_value_get_boxed(v:*const GValue)->P;
 fn g_value_unset(v:*mut GValue);
 fn g_boxed_free(gtype:usize,boxed:P);
 #[cfg(debug_assertions)] fn g_signal_emit_by_name(instance:P,signal:*const c_char,...);
 fn g_signal_connect_data(instance:P,signal:*const c_char,cb:P,data:P,destroy:Option<unsafe extern "C" fn(P,P)>,flags:u32)->u64;
}
#[link(name="glib-2.0")]
unsafe extern "C"{
 fn g_timeout_add(ms:u32,cb:unsafe extern "C" fn(P)->i32,data:P)->u32;
 fn g_source_remove(id:u32)->i32;
 fn g_get_user_special_dir(which:i32)->*const c_char;
 fn g_filename_to_uri(name:*const c_char,host:*const c_char,error:*mut P)->*mut c_char;
 fn g_free(p:P);
 fn g_slist_free(list:*mut GSList);
}
fn c(s:&str)->CString{CString::new(s.replace('\0',"�")).expect("sanitized")}
fn path_c(p:&Path)->Option<CString>{CString::new(p.as_os_str().as_bytes()).ok()}
fn text(p:*const c_char)->String{if p.is_null(){String::new()}else{unsafe{CStr::from_ptr(p)}.to_string_lossy().into_owned()}}
fn bytes_path(p:*const c_char)->Option<PathBuf>{if p.is_null(){None}else{Some(PathBuf::from(OsString::from_vec(unsafe{CStr::from_ptr(p)}.to_bytes().to_vec())))}}
fn decode_path(e:&Entry)->Option<PathBuf>{
 let b=e.path_hex.as_bytes();if b.len()%2!=0{return None};let v=(0..b.len()).step_by(2).map(|i|u8::from_str_radix(std::str::from_utf8(&b[i..i+2]).ok()?,16).ok()).collect::<Option<Vec<_>>>()?;
 Some(PathBuf::from(OsString::from_vec(v)))
}
fn home()->PathBuf{std::env::var_os("HOME").map(PathBuf::from).unwrap_or_else(||PathBuf::from("/"))}
fn roots()->Vec<PathBuf>{let mut v=vec![];for i in [2,1,4,7,3,0]{if let Some(p)=bytes_path(unsafe{g_get_user_special_dir(i)}){if p!=home()&&p.is_dir()&&!v.contains(&p){v.push(p)}}}v}
fn icon(k:&str)->&'static str{match k{"folders"=>"folder-symbolic","links"=>"emblem-symbolic-link","documents"=>"x-office-document-symbolic","images"=>"image-x-generic-symbolic","videos"=>"video-x-generic-symbolic","music"=>"audio-x-generic-symbolic","archives"=>"package-x-generic-symbolic","apk"=>"application-x-executable-symbolic","artifacts"=>"text-html-symbolic","code"=>"text-x-script-symbolic",_=>"text-x-generic-symbolic"}}
#[derive(Clone,Debug)]enum Mode{Overview,Folder(PathBuf),Category(String),Favorites}
#[derive(Default,Clone,Serialize,Deserialize)]#[serde(default)]struct Settings{sort:String,hidden:bool,start:String,favorites:Vec<String>}
#[derive(Clone)]struct Clip{path:PathBuf,cut:bool}
enum Action{Rows(Result<Vec<Entry>,String>),Done(Result<String,String>),Info(Result<String,String>)}
struct Reply{generation:u64,action:Action}
#[cfg(debug_assertions)]#[repr(C)]struct Point{x:f32,y:f32}
#[repr(C)]struct GSList{data:P,next:*mut GSList}
#[repr(C)]struct GValue{gtype:usize,data:[usize;2]}
struct Bound{path:PathBuf,kind:String,row:P,img:P,badge:P,loaded:bool}
struct FileListGuard(*mut GSList);
impl Drop for FileListGuard{fn drop(&mut self){unsafe{g_slist_free(self.0)}}}
struct State{
 app:P,initial_folder:Option<PathBuf>,win:Cell<P>,list:Cell<P>,drop_target:Cell<P>,model:Cell<P>,selection:Cell<P>,location:Cell<P>,search:Cell<P>,status:Cell<P>,
 mode:RefCell<Mode>,rows:RefCell<Vec<Entry>>,visible:RefCell<Vec<Entry>>,settings:RefCell<Settings>,clip:RefCell<Option<Clip>>,
 generation:Cell<u64>,timer:Cell<u32>,
 bound:RefCell<HashMap<usize,Bound>>,cache:RefCell<HashMap<PathBuf,preview::Preview>>,pending:RefCell<HashSet<PathBuf>>,preview_tx:mpsc::SyncSender<preview::Job>,preview_rx:mpsc::Receiver<preview::ResultItem>,tx:mpsc::Sender<Reply>,rx:mpsc::Receiver<Reply>,busy:Cell<bool>,transfer_busy:Cell<bool>,ignore_search:Cell<bool>,qa_stage:Cell<u8>,
}
fn save_settings(s:&Settings)->io::Result<()>{
 let base=core::state();fs::DirBuilder::new().recursive(true).mode(0o700).create(&base)?;
 if fs::symlink_metadata(&base)?.file_type().is_symlink(){return Err(io::Error::other("unsafe settings directory"))}
 let data=serde_json::to_vec(s).map_err(io::Error::other)?;
 let tmp=base.join(format!(".settings-{}-{}",std::process::id(),SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_nanos()));
 let mut f=OpenOptions::new().write(true).create_new(true).mode(0o600).open(&tmp)?;
 let r=(||{f.write_all(&data)?;f.sync_all()?;fs::rename(&tmp,base.join("settings.json"))})();if r.is_err(){let _=fs::remove_file(tmp);}r
}
impl State{
 fn status(&self,s:&str){unsafe{gtk_label_set_text(self.status.get(),c(s).as_ptr())}}
 fn location(&self,s:&str){unsafe{gtk_editable_set_text(self.location.get(),c(s).as_ptr())}}
 fn q(&self)->String{text(unsafe{gtk_editable_get_text(self.search.get())})}
 fn clear_search(&self){self.ignore_search.set(true);unsafe{gtk_editable_set_text(self.search.get(),c("").as_ptr())};self.ignore_search.set(false)}
 fn sort(&self)->String{let s=self.settings.borrow().sort.clone();if matches!(s.as_str(),"name"|"type"){s}else{"recent".into()}}
 fn advance(&self)->u64{let g=self.generation.get()+1;self.generation.set(g);self.cache.borrow_mut().clear();self.pending.borrow_mut().clear();g}
 fn publish_rows(&self,mut rows:Vec<Entry>){if matches!(*self.mode.borrow(),Mode::Folder(_)|Mode::Category(_)){core::sorted(&mut rows,&self.sort())}*self.rows.borrow_mut()=rows;self.render()}
 fn render(&self){
  let q=self.q().to_lowercase();
  let filter=matches!(*self.mode.borrow(),Mode::Folder(_));
  let rows=self.rows.borrow();let count=rows.iter().filter(|e|!filter||q.is_empty()||e.name.to_lowercase().contains(&q)).count();
  let subset=rows.iter().filter(|e|!filter||q.is_empty()||e.name.to_lowercase().contains(&q)).take(1000).cloned().collect::<Vec<_>>();drop(rows);
  let strings=subset.iter().map(|e|c(&e.name)).collect::<Vec<_>>();let mut ptrs=strings.iter().map(|s|s.as_ptr()).collect::<Vec<_>>();ptrs.push(ptr::null());
  *self.visible.borrow_mut()=subset;
  unsafe{gtk_single_selection_set_selected(self.selection.get(),GTK_INVALID);gtk_string_list_splice(self.model.get(),0,g_list_model_get_n_items(self.model.get()),ptrs.as_ptr())}
  self.status(&format!("{count} объектов{}",if count>1000{" · показаны первые 1000"}else{""}));
 }
 fn folder(&self,p:PathBuf){
  let p=if p.is_absolute(){p}else{match &*self.mode.borrow(){Mode::Folder(dir)=>dir.join(p),_=>home().join(p)}};
  *self.mode.borrow_mut()=Mode::Folder(p.clone());self.location(&p.to_string_lossy());self.clear_search();self.publish_rows(Vec::new());self.status("Загрузка…");
  let g=self.advance();self.busy.set(true);let tx=self.tx.clone();let hidden=self.settings.borrow().hidden;let sort=self.sort();
  thread::spawn(move||{let r=core::list(&p,hidden).map(|mut rows|{core::sorted(&mut rows,&sort);rows}).map_err(|e|e.to_string());let _=tx.send(Reply{generation:g,action:Action::Rows(r)});});
 }
 fn overview(&self){self.advance();self.busy.set(false);*self.mode.borrow_mut()=Mode::Overview;self.location(&home().to_string_lossy());self.clear_search();let mut paths=vec![home()];paths.extend(roots());paths.extend([PathBuf::from("/mnt"),PathBuf::from("/media"),PathBuf::from("/")]);let mut rows=vec![];for p in paths{if !p.is_dir(){continue}if let Some(e)=core::make(&p){rows.push(e)}else if p==Path::new("/"){rows.push(Entry{name:"/".into(),path_hex:core::hex(&p),parent:"/".into(),kind:"folders".into(),bytes:0,modified:0,is_dir:true,is_symlink:false})}}self.publish_rows(rows);self.status("Обзор · локальные папки")}
 fn favorites(&self){self.advance();self.busy.set(false);*self.mode.borrow_mut()=Mode::Favorites;self.location("Избранное");self.clear_search();let rows=self.settings.borrow().favorites.iter().filter_map(|p|core::make(Path::new(p))).collect();self.publish_rows(rows);self.status("Избранное")}
 fn category(&self,k:&str,index:bool,reset:bool){*self.mode.borrow_mut()=Mode::Category(k.into());self.location(&format!("Индекс · {k}"));if reset{self.clear_search();self.publish_rows(Vec::new())}let q=self.q();let k=k.to_owned();let sort=self.sort();let rs=roots();let index=index||!core::state().join("index.sqlite").exists();self.status(if index{"Обновление локального индекса…"}else{"Поиск в индексе…"});let g=self.advance();self.busy.set(true);let tx=self.tx.clone();
 thread::spawn(move||{let r=(||{if index&&!rs.is_empty(){core::index(&rs)?;}let mut rows=core::query(&k,&q)?;core::sorted(&mut rows,&sort);Ok::<_,anyhow::Error>(rows)})().map_err(|e|e.to_string());let _=tx.send(Reply{generation:g,action:Action::Rows(r)});});
 }
 fn refresh(&self){let mode=self.mode.borrow().clone();match mode{Mode::Overview=>self.overview(),Mode::Favorites=>self.favorites(),Mode::Folder(p)=>self.folder(p),Mode::Category(k)=>self.category(&k,true,false)}}
 fn selected(&self)->Option<Entry>{let n=unsafe{gtk_single_selection_get_selected(self.selection.get())};self.visible.borrow().get(n as usize).cloned()}
 fn parent(&self){let mode=self.mode.borrow().clone();match mode{Mode::Folder(p)=>{if let Some(p)=p.parent(){self.folder(p.to_path_buf())}else{self.overview()}},_=>self.overview()}}
 fn favorite(&self){let Some(p)=self.selected().and_then(|e|decode_path(&e))else{return};let Some(s)=p.to_str()else{self.status("Имя не UTF-8: избранное не изменено");return};let mut settings=self.settings.borrow_mut();if let Some(i)=settings.favorites.iter().position(|v|v==s){settings.favorites.remove(i);}else{settings.favorites.push(s.to_owned())}let r=save_settings(&settings);drop(settings);match r{Ok(_)=>self.status("Избранное обновлено"),Err(e)=>self.status(&e.to_string())}}
 fn selected_folder(&self)->Option<PathBuf>{match &*self.mode.borrow(){Mode::Folder(p)=>Some(p.clone()),_=>None}}
 fn operation<F>(&self,f:F)where F:FnOnce()->io::Result<String>+Send+'static{
 if self.busy.get()||self.transfer_busy.get(){self.status("Дождитесь текущей операции");return}let g=self.generation.get();self.transfer_busy.set(true);self.status("Операция…");let tx=self.tx.clone();thread::spawn(move||{let _=tx.send(Reply{generation:g,action:Action::Done(f().map_err(|e|e.to_string()))});});
 }
}
fn state(p:P)->&'static State{unsafe{&*(p.cast::<State>())}}
fn connect(obj:P,signal:&str,cb:P,p:P){unsafe{g_signal_connect_data(obj,c(signal).as_ptr(),cb,p,None,0);}}
struct DragData{state:P,item:P}
unsafe extern "C" fn drop_drag(p:P,_:P){unsafe{drop(Box::from_raw(p.cast::<DragData>()))}}
fn files_value(paths:&[PathBuf])->Option<GValue>{unsafe{
 let mut files=vec![];
 for path in paths{let Some(path)=path_c(path)else{for f in files{g_object_unref(f)}return None};files.push(g_file_new_for_path(path.as_ptr()));}
 let kind=gdk_file_list_get_type();let filelist=gdk_file_list_new_from_array(files.as_mut_ptr(),files.len());for f in files{g_object_unref(f);}if filelist.is_null(){return None}
 let mut value=GValue{gtype:0,data:[0;2]};g_value_init(&mut value,kind);g_value_set_boxed(&mut value,filelist);g_boxed_free(kind,filelist);Some(value)
}}
unsafe extern "C" fn drag_prepare(_:P,_:f64,_:f64,p:P)->P{
 let d=unsafe{&*p.cast::<DragData>()};let s=state(d.state);let i=unsafe{gtk_list_item_get_position(d.item)} as usize;
 let e=s.visible.borrow().get(i).cloned();let Some(path)=e.and_then(|e|decode_path(&e))else{return NONE};
 if !path.symlink_metadata().is_ok_and(|m|m.is_file()||m.is_dir()){return NONE}
 let Some(mut value)=files_value(&[path])else{return NONE};unsafe{let provider=gdk_content_provider_new_for_value(&value);g_value_unset(&mut value);provider}
}
fn target_for(s:&State,x:f64,y:f64)->Option<PathBuf>{
 unsafe{let mut w=gtk_widget_pick(s.list.get(),x,y,0);while !w.is_null(){
  let p=s.bound.borrow().values().find(|r|r.row==w).map(|r|r.path.clone());
  if let Some(path)=p{if path.symlink_metadata().is_ok_and(|m|m.is_dir()){return Some(path)}if path.symlink_metadata().is_ok_and(|m|m.file_type().is_symlink()){return None}break}w=gtk_widget_get_parent(w);
 }}
 s.selected_folder()
}
fn drop_paths(s:&State,paths:Vec<PathBuf>,dest:PathBuf)->bool{
 if s.busy.get()||s.transfer_busy.get()||paths.is_empty()||paths.len()>32{return false}
 let mut names=HashSet::new();for path in &paths{
  let Some(n)=path.file_name()else{return false};
  if !names.insert(n.to_owned())||!path.symlink_metadata().is_ok_and(|m|m.is_file()||m.is_dir())||dest.join(n).symlink_metadata().is_ok(){s.status("Перетаскивание: обычные файлы и папки без перезаписи");return false}
 }
 s.operation(move||{let total=paths.len();let mut copied=0;for path in paths{let dst=dest.join(path.file_name().unwrap());if let Err(e)=safe_copy(&path,&dst){return Err(io::Error::other(format!("Скопировано {copied}/{total}: {e}")))}copied+=1;}Ok(format!("Скопировано {copied}/{total} · оригиналы сохранены"))});true
}
unsafe extern "C" fn drop_files(_:P,value:*const GValue,x:f64,y:f64,p:P)->i32{
 let s=state(p);let Some(dest)=target_for(s,x,y)else{return 0};if value.is_null(){return 0}let boxed=unsafe{g_value_get_boxed(value)};if boxed.is_null(){return 0}let mut files=unsafe{gdk_file_list_get_files(boxed)};let _guard=FileListGuard(files);let mut paths=vec![];
 while !files.is_null(){if paths.len()>=32{return 0}unsafe{let f=(*files).data;if g_file_is_native(f)==0{return 0}let raw=g_file_get_path(f);let path=bytes_path(raw);if !raw.is_null(){g_free(raw.cast())}let Some(path)=path else{return 0};paths.push(path);files=(*files).next}}
 drop_paths(s,paths,dest) as i32
}
fn button(b:P,icon:&str,tip:&str,cb:P,data:P){unsafe{let w=gtk_button_new_from_icon_name(c(icon).as_ptr());gtk_widget_set_tooltip_text(w,c(tip).as_ptr());connect(w,"clicked",cb,data);gtk_box_append(b,w);}}
fn label(s:&str)->P{unsafe{let l=gtk_label_new(c(s).as_ptr());gtk_label_set_xalign(l,0.0);l}}
unsafe extern "C" fn setup(_:P,item:P,p:P){unsafe{
 let box_=gtk_box_new(0,12);gtk_widget_set_margin_top(box_,7);gtk_widget_set_margin_bottom(box_,7);gtk_widget_set_margin_start(box_,10);gtk_widget_set_margin_end(box_,10);
 let image=gtk_image_new();gtk_image_set_pixel_size(image,32);gtk_box_append(box_,image);
 let column=gtk_box_new(1,3);gtk_widget_set_hexpand(column,1);let title=label("");gtk_label_set_ellipsize(title,3);gtk_widget_add_css_class(title,c("heading").as_ptr());gtk_box_append(column,title);let subtitle=label("");gtk_label_set_ellipsize(subtitle,3);gtk_widget_add_css_class(subtitle,c("dim-label").as_ptr());gtk_box_append(column,subtitle);gtk_box_append(box_,column);
 let badge=label("");gtk_widget_add_css_class(badge,c("dim-label").as_ptr());gtk_widget_set_visible(badge,0);gtk_box_append(box_,badge);
 gtk_list_item_set_child(item,box_);
 let drag=gtk_drag_source_new();gtk_drag_source_set_actions(drag,1);
 let data=Box::into_raw(Box::new(DragData{state:p,item})).cast();
 g_signal_connect_data(drag,c("prepare").as_ptr(),drag_prepare as P,data,Some(drop_drag),0);gtk_widget_add_controller(box_,drag);
}}
unsafe extern "C" fn bind(_:P,item:P,p:P){let s=state(p);let i=unsafe{gtk_list_item_get_position(item)} as usize;let e=s.visible.borrow().get(i).cloned();if let Some(e)=e{unsafe{
 let b=gtk_list_item_get_child(item);let img=gtk_widget_get_first_child(b);let col=gtk_widget_get_next_sibling(img);let title=gtk_widget_get_first_child(col);let sub=gtk_widget_get_next_sibling(title);let badge=gtk_widget_get_next_sibling(col);
 gtk_image_set_from_icon_name(img,c(icon(&e.kind)).as_ptr());gtk_label_set_text(title,c(&e.name).as_ptr());let detail=if matches!(*s.mode.borrow(),Mode::Folder(_)){if e.is_dir{String::new()}else{format!("{:.1} КиБ",e.bytes as f64/1024.)}}else{e.parent.clone()};gtk_label_set_text(sub,c(&detail).as_ptr());gtk_widget_set_visible(sub,(!detail.is_empty()) as i32);gtk_widget_set_visible(badge,0);
 if let Some(path)=decode_path(&e){let eligible=!e.is_dir&&!e.is_symlink&&(e.kind=="images"||matches!(e.kind.as_str(),"artifacts"|"documents"|"code"));
  let mut loaded=!eligible;if let Some(v)=s.cache.borrow().get(&path){preview::apply(v,img,badge);loaded=true}
  s.bound.borrow_mut().insert(item as usize,Bound{path,kind:e.kind,row:b,img,badge,loaded});
 }
 }}}
unsafe extern "C" fn unbind(_:P,item:P,p:P){state(p).bound.borrow_mut().remove(&(item as usize));}

unsafe extern "C" fn activated(_:P,pos:u32,p:P){let s=state(p);let e=s.visible.borrow().get(pos as usize).cloned();if let Some(e)=e{if let Some(path)=decode_path(&e){if e.is_dir{s.folder(path)}else if let Some(cpath)=path_c(&path){unsafe{let uri=g_filename_to_uri(cpath.as_ptr(),ptr::null(),ptr::null_mut());if !uri.is_null(){let ok=g_app_info_launch_default_for_uri(uri,NONE,ptr::null_mut());g_free(uri.cast());if ok==0{s.status("Не удалось открыть файл")}}}}}}}
unsafe extern "C" fn go(_:P,p:P){let s=state(p);s.folder(PathBuf::from(text(unsafe{gtk_editable_get_text(s.location.get())})))}
unsafe extern "C" fn up(_:P,p:P){state(p).parent()}
unsafe extern "C" fn go_home(_:P,p:P){state(p).folder(home())}
unsafe extern "C" fn refresh(_:P,p:P){state(p).refresh()}
unsafe extern "C" fn fav(_:P,p:P){state(p).favorite()}
unsafe extern "C" fn search(_:P,p:P){let s=state(p);if s.ignore_search.get(){return}let mode=s.mode.borrow().clone();match mode{Mode::Folder(_)=>s.render(),Mode::Category(k)=>{s.category(&k,false,false)},_=>{}}}
unsafe extern "C" fn sort_changed(drop:P,_:P,p:P){let s=state(p);let i=unsafe{gtk_drop_down_get_selected(drop)} as usize;if let Some(sort)=["recent","name","type"].get(i){s.settings.borrow_mut().sort=sort.to_string();if let Err(e)=save_settings(&s.settings.borrow()){s.status(&e.to_string())}let sort=s.sort();core::sorted(&mut s.rows.borrow_mut(),&sort);s.render();}}
unsafe extern "C" fn hidden_toggle(btn:P,p:P){let s=state(p);s.settings.borrow_mut().hidden=unsafe{gtk_toggle_button_get_active(btn)}!=0;if let Err(e)=save_settings(&s.settings.borrow()){s.status(&e.to_string())}let mode=s.mode.borrow().clone();if let Mode::Folder(path)=mode{s.folder(path)}}
unsafe extern "C" fn start_toggle(btn:P,p:P){let s=state(p);s.settings.borrow_mut().start=if unsafe{gtk_toggle_button_get_active(btn)}!=0{"recent".into()}else{"overview".into()};if let Err(e)=save_settings(&s.settings.borrow()){s.status(&e.to_string())}}
struct Nav{state:P,kind:String}
unsafe extern "C" fn nav(_:P,p:P){let n=unsafe{&*p.cast::<Nav>()};let s=state(n.state);match n.kind.as_str(){"overview"=>s.overview(),"favorites"=>s.favorites(),k=>s.category(k,false,true)}}
unsafe extern "C" fn drop_nav(p:P,_:P){unsafe{drop(Box::from_raw(p.cast::<Nav>()))}}
unsafe extern "C" fn tick(p:P)->i32{let s=state(p);
 while let Ok(r)=s.rx.try_recv(){match r.action{
  Action::Rows(rows)=>{if r.generation!=s.generation.get(){continue}s.busy.set(false);match rows{Ok(rows)=>s.publish_rows(rows),Err(e)=>s.status(&e)}},
  Action::Done(result)=>{s.transfer_busy.set(false);if r.generation!=s.generation.get(){continue}match result{Ok(msg)=>{s.refresh();s.status(&msg)},Err(e)=>s.status(&e)}},
  Action::Info(result)=>{if r.generation!=s.generation.get(){continue}match result{Ok(msg)=>info_dialog(s,&msg),Err(e)=>s.status(&e)}}
 }}
 while let Ok(r)=s.preview_rx.try_recv(){
  if r.generation!=s.generation.get(){continue}
  s.pending.borrow_mut().remove(&r.path);
  {let mut cache=s.cache.borrow_mut();if cache.len()>=256{if let Some(k)=cache.keys().next().cloned(){cache.remove(&k);}}cache.insert(r.path.clone(),r.preview.clone());}
  let targets=s.bound.borrow_mut().values_mut().filter(|b|b.path==r.path).map(|b|{b.loaded=true;(b.img,b.badge)}).collect::<Vec<_>>();
  for (img,badge) in targets{preview::apply(&r.preview,img,badge);}
 }
 if !s.busy.get(){
  let mut pending=s.pending.borrow_mut();
  for b in s.bound.borrow().values(){if pending.len()>=24{break}if b.loaded||pending.contains(&b.path){continue}
   if s.preview_tx.try_send(preview::Job{generation:s.generation.get(),path:b.path.clone(),kind:b.kind.clone()}).is_ok(){pending.insert(b.path.clone());}
  }
 }
 1
}
// Local file operations refuse replacement, including across filesystems.
fn name_ok(s:&str)->bool{!s.is_empty()&&s!="."&&s!=".."&&!s.contains('/')&&!s.contains('\0')}
fn file_stamp(m:&fs::Metadata)->(u64,u64,u64,i64,i64,i64,i64){(m.dev(),m.ino(),m.len(),m.mtime(),m.mtime_nsec(),m.ctime(),m.ctime_nsec())}
fn object_stamp(m:&fs::Metadata)->(u64,u64,u64,i64,i64){(m.dev(),m.ino(),m.len(),m.mtime(),m.mtime_nsec())}
fn unique_temp(prefix:&str)->String{format!("{prefix}-{}-{}",std::process::id(),SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_nanos())}
fn copy_to(from:&mut fs::File,before:&fs::Metadata,dest:&Path)->io::Result<fs::File>{
 use rustix::fs::{openat,linkat,unlinkat,renameat_with,AtFlags,OFlags,RenameFlags,Mode as Perm};
 if !before.is_file(){return Err(io::Error::other("Копировать можно только обычные файлы"))}
 let parent=dest.parent().ok_or_else(||io::Error::other("Нет папки назначения"))?;
 let filename=dest.file_name().ok_or_else(||io::Error::other("Нет имени назначения"))?;
 let dir=tree_copy::open_dir(parent)?;
 let temp=unique_temp(".notai-copy");
 let out=openat(&dir,temp.as_str(),OFlags::RDWR|OFlags::CREATE|OFlags::EXCL|OFlags::CLOEXEC,Perm::from_raw_mode(0o600))?;
 let mut out=fs::File::from(out);
 let result=(||{
  let n=io::copy(&mut (&mut *from).take(before.len()),&mut out)?;
  if n!=before.len()||file_stamp(before)!=file_stamp(&from.metadata()?){return Err(io::Error::other("Исходный файл изменился"))}
  out.sync_all()?;
  // Prefer atomic no-replace rename, also useful on FAT/exFAT; hard-link
  // fallback is equally no-clobber where the rename flag is unsupported.
  if let Err(e)=renameat_with(&dir,temp.as_str(),&dir,filename,RenameFlags::NOREPLACE){
   if !matches!(e.raw_os_error(),libc::EINVAL|libc::ENOSYS|libc::EOPNOTSUPP){return Err(e.into())}
   linkat(&dir,temp.as_str(),&dir,filename,AtFlags::empty())?;
  }
  rustix::fs::fsync(&dir)?;Ok(())
 })();
 let _=unlinkat(&dir,temp.as_str(),AtFlags::empty());result.map(|_|out)
}
fn safe_copy(src:&Path,dest:&Path)->io::Result<()>{
 use rustix::fs::{openat,statat,AtFlags,Mode};
 let parent=tree_copy::open_dir(src.parent().ok_or_else(||io::Error::other("Нет исходной папки"))?)?;
 let name=src.file_name().ok_or_else(||io::Error::other("Нет исходного имени"))?;
 let st=statat(&parent,name,AtFlags::SYMLINK_NOFOLLOW)?;
 let kind=st.st_mode&libc::S_IFMT;
 if kind!=libc::S_IFREG&&kind!=libc::S_IFDIR{return Err(io::Error::other("Ссылки и специальные файлы не копируются"))}
 let mut from=fs::File::from(openat(&parent,name,tree_copy::FILE_FLAGS,Mode::empty())?);
 let before=from.metadata()?;
 if before.ino()!=st.st_ino as u64||before.dev()!=st.st_dev as u64{return Err(io::Error::other("Исходный объект изменился"))}
 if before.is_dir(){
  let dir=tree_copy::open_dir(dest.parent().ok_or_else(||io::Error::other("Нет папки назначения"))?)?;
  return tree_copy::copy_tree(&from,&dir,dest.file_name().ok_or_else(||io::Error::other("Нет имени назначения"))?);
 }
 copy_to(&mut from,&before,dest).map(|_|())
}
fn same_bytes(left:&mut fs::File,right:&mut fs::File,len:u64)->io::Result<bool>{
 left.seek(SeekFrom::Start(0))?;right.seek(SeekFrom::Start(0))?;
 let mut a=[0u8;65536];let mut b=[0u8;65536];let mut remaining=len;
 while remaining>0{let n=remaining.min(a.len() as u64) as usize;left.read_exact(&mut a[..n])?;right.read_exact(&mut b[..n])?;if a[..n]!=b[..n]{return Ok(false)}remaining-=n as u64}
 Ok(true)
}
fn no_clobber_move(src:&Path,dst:&Path)->io::Result<()>{
 use rustix::fs::{renameat_with,RenameFlags,openat,mkdirat,unlinkat,OFlags,AtFlags,Mode as Perm};
 let parent=src.parent().ok_or_else(||io::Error::other("Нет исходной папки"))?;
 let name=src.file_name().ok_or_else(||io::Error::other("Нет исходного имени"))?;
 let dir=tree_copy::open_dir(parent)?;
 let dest_dir=tree_copy::open_dir(dst.parent().ok_or_else(||io::Error::other("Нет папки назначения"))?)?;
 let dest_name=dst.file_name().ok_or_else(||io::Error::other("Нет имени назначения"))?;
 match renameat_with(&dir,name,&dest_dir,dest_name,RenameFlags::NOREPLACE){Ok(())=>return Ok(()),Err(e) if e.raw_os_error()==libc::EXDEV=>{},Err(e)=>return Err(e.into())}
 let source=openat(&dir,name,OFlags::RDONLY|OFlags::NOFOLLOW|OFlags::NONBLOCK|OFlags::CLOEXEC,Perm::empty())?;
 let mut source=fs::File::from(source);let before=source.metadata()?;
 if before.is_dir(){return Err(io::Error::other("Перемещение папок между дисками не выполняется: скопируйте папку и проверьте копию, затем уберите исходную в корзину вручную."))}
 let mut dest=copy_to(&mut source,&before,dst)?;
 // The destination is complete and fsynced. Never unlink an arbitrary name:
 // re-open the original entry and verify its identity before quarantining it
 // in our private same-FS directory. If recheck fails, keep both files.
 let current=fs::File::from(openat(&dir,name,OFlags::RDONLY|OFlags::NOFOLLOW|OFlags::NONBLOCK|OFlags::CLOEXEC,Perm::empty())?);
 if file_stamp(&current.metadata()?)!=file_stamp(&before){return Err(io::Error::other("Копия создана; исходник изменился и сохранён"))}
 let q=unique_temp(".notai-move");
 mkdirat(&dir,q.as_str(),Perm::from_raw_mode(0o700))?;
 let quarantine=match openat(&dir,q.as_str(),OFlags::DIRECTORY|OFlags::RDONLY|OFlags::NOFOLLOW|OFlags::CLOEXEC,Perm::empty()){Ok(fd)=>fd,Err(e)=>{let _=unlinkat(&dir,q.as_str(),AtFlags::REMOVEDIR);return Err(e.into())}};
 if let Err(e)=renameat_with(&dir,name,&quarantine,"source",RenameFlags::NOREPLACE){let _=unlinkat(&dir,q.as_str(),AtFlags::REMOVEDIR);return Err(e.into())}
 let check=(||->io::Result<bool>{
  let mut pinned=fs::File::from(openat(&quarantine,"source",OFlags::RDONLY|OFlags::NOFOLLOW|OFlags::NONBLOCK|OFlags::CLOEXEC,Perm::empty())?);
  let qm=pinned.metadata()?;let dm=dest.metadata()?;
  if object_stamp(&qm)!=object_stamp(&before)||dm.len()!=before.len()||!same_bytes(&mut pinned,&mut dest,before.len())?{return Ok(false)}
  // Rename changes ctime; compare original object identity/mtime, and
  // require full timestamps to stay constant across the content recheck.
  if file_stamp(&qm)!=file_stamp(&pinned.metadata()?)||file_stamp(&dm)!=file_stamp(&dest.metadata()?){return Ok(false)}
  let current=fs::File::from(openat(&quarantine,"source",OFlags::RDONLY|OFlags::NOFOLLOW|OFlags::NONBLOCK|OFlags::CLOEXEC,Perm::empty())?);
  if file_stamp(&current.metadata()?)!=file_stamp(&qm){return Ok(false)}
  // The published destination name must still denote the verified bytes,
  // not an unlinked/replaced inode held open only by this process.
  let dest_current=OpenOptions::new().read(true).custom_flags(libc::O_NOFOLLOW|libc::O_NONBLOCK).open(dst)?;
  if file_stamp(&dest_current.metadata()?)!=file_stamp(&dm){return Ok(false)}
  unlinkat(&quarantine,"source",AtFlags::empty())?;Ok(true)
 })();
 if matches!(check,Ok(true)){let _=unlinkat(&dir,q.as_str(),AtFlags::REMOVEDIR);return Ok(())}
 // Restore without replacing a concurrently created source name. If the
 // original name was reused, preserve the quarantined file and show where.
 if renameat_with(&quarantine,"source",&dir,name,RenameFlags::NOREPLACE).is_ok(){
  let _=unlinkat(&dir,q.as_str(),AtFlags::REMOVEDIR);return Err(io::Error::other("Копия создана; исходный файл изменился и сохранён"))
 }
 Err(io::Error::other(format!("Копия создана; исходный объект сохранён в {}",parent.join(q).join("source").display())))
}
unsafe extern "C" fn copy(_:P,p:P){let s=state(p);if let Some(path)=s.selected().and_then(|e|decode_path(&e)){*s.clip.borrow_mut()=Some(Clip{path,cut:false});s.status("Выбран объект для копирования")}}
unsafe extern "C" fn cut(_:P,p:P){let s=state(p);if let Some(path)=s.selected().and_then(|e|decode_path(&e)){*s.clip.borrow_mut()=Some(Clip{path,cut:true});s.status("Выбран объект для перемещения")}}
unsafe extern "C" fn paste(_:P,p:P){let s=state(p);let Some(clip)=s.clip.borrow().clone()else{return};let Some(dir)=s.selected_folder()else{return};let Some(name)=clip.path.file_name()else{return};let dst=dir.join(name);s.operation(move||{if clip.cut{no_clobber_move(&clip.path,&dst)?;Ok("Перемещено без перезаписи".into())}else{safe_copy(&clip.path,&dst)?;Ok("Скопировано без перезаписи".into())}})}
#[derive(Clone)]enum DialogOp{Mkdir(PathBuf),Rename(PathBuf),Trash(PathBuf)}
struct Dialog{state:P,entry:P,op:DialogOp}
unsafe extern "C" fn drop_dialog(p:P,_:P){unsafe{drop(Box::from_raw(p.cast::<Dialog>()))}}
unsafe extern "C" fn dialog_response(d:P,r:i32,p:P){
 let data=unsafe{&*p.cast::<Dialog>()};let s=state(data.state);let op=data.op.clone();let value=if data.entry.is_null(){String::new()}else{text(unsafe{gtk_editable_get_text(data.entry)})};unsafe{gtk_window_destroy(d)};if r!=-5{return}
 match op{
 DialogOp::Mkdir(dir)=>{if !name_ok(&value){s.status("Недопустимое имя");return}s.operation(move||{fs::create_dir(dir.join(value))?;Ok("Папка создана".into())})},
 DialogOp::Rename(src)=>{if !name_ok(&value){s.status("Недопустимое имя");return}let Some(parent)=src.parent()else{return};let dst=parent.join(value);s.operation(move||{no_clobber_move(&src,&dst)?;Ok("Переименовано без перезаписи".into())})},
 DialogOp::Trash(src)=>{s.operation(move||{let path=path_c(&src).ok_or_else(||io::Error::other("Недопустимый путь"))?;unsafe{let f=g_file_new_for_path(path.as_ptr());let ok=g_file_trash(f,NONE,ptr::null_mut());g_object_unref(f);if ok==0{return Err(io::Error::other("Не удалось переместить в корзину"))}}Ok("Перемещено в корзину".into())})}
 }
}
fn dialog(s:&State,op:DialogOp,title:&str,initial:&str){unsafe{
 let d=gtk_dialog_new();gtk_window_set_title(d,c(title).as_ptr());gtk_window_set_transient_for(d,s.win.get());gtk_window_set_modal(d,1);
 let content=gtk_dialog_get_content_area(d);let entry=if matches!(op,DialogOp::Trash(_)){gtk_box_append(content,label("Переместить выбранный объект в системную корзину?"));NONE}else{let e=gtk_entry_new();gtk_editable_set_text(e,c(initial).as_ptr());gtk_box_append(content,e);e};
 gtk_dialog_add_button(d,c("Отмена").as_ptr(),-6);gtk_dialog_add_button(d,c("Подтвердить").as_ptr(),-5);
 let data=Box::into_raw(Box::new(Dialog{state:s as *const _ as P,entry,op})).cast();g_signal_connect_data(d,c("response").as_ptr(),dialog_response as P,data,Some(drop_dialog),0);gtk_window_present(d);
}}
unsafe extern "C" fn mkdir(_:P,p:P){let s=state(p);if let Some(dir)=s.selected_folder(){dialog(s,DialogOp::Mkdir(dir),"Новая папка","Новая папка")}}
unsafe extern "C" fn rename(_:P,p:P){let s=state(p);if let Some(e)=s.selected(){if let Some(path)=decode_path(&e){dialog(s,DialogOp::Rename(path),"Переименовать",&e.name)}}}
unsafe extern "C" fn trash(_:P,p:P){let s=state(p);if let Some(e)=s.selected(){if let Some(path)=decode_path(&e){dialog(s,DialogOp::Trash(path),"В корзину","")}}}
unsafe extern "C" fn close_info(d:P,_:i32,_:P){unsafe{gtk_window_destroy(d)}}
fn info_dialog(s:&State,msg:&str){unsafe{let d=gtk_dialog_new();gtk_window_set_title(d,c("Происхождение").as_ptr());gtk_window_set_default_size(d,520,280);gtk_window_set_transient_for(d,s.win.get());gtk_window_set_modal(d,1);let content=gtk_dialog_get_content_area(d);let l=label(msg);gtk_label_set_wrap(l,1);gtk_box_append(content,l);gtk_dialog_add_button(d,c("Закрыть").as_ptr(),-6);connect(d,"response",close_info as P,NONE);gtk_window_present(d);}}
fn run_provenance(s:&State,path:PathBuf,anchor:Option<PathBuf>){
 let g=s.generation.get();let tx=s.tx.clone();s.status("Проверка происхождения выбранного файла…");thread::spawn(move||{let r=preview::inspect_selected(&path,anchor.as_deref()).map_err(|e|e.to_string());let _=tx.send(Reply{generation:g,action:Action::Info(r)});});
}
struct KeyChoice{state:P,path:PathBuf}
unsafe extern "C" fn key_choice_drop(p:P,_:P){unsafe{drop(Box::from_raw(p.cast::<KeyChoice>()))}}
unsafe extern "C" fn key_chosen(d:P,response:i32,p:P){let data=unsafe{&*p.cast::<KeyChoice>()};let s=state(data.state);let path=data.path.clone();
 let anchor=if response==-3{unsafe{let f=gtk_file_chooser_get_file(d);if f.is_null(){None}else{let raw=g_file_get_path(f);let a=bytes_path(raw);if !raw.is_null(){g_free(raw.cast())}g_object_unref(f);a}}}else{None};
 unsafe{gtk_native_dialog_destroy(d);g_object_unref(d)};if let Some(anchor)=anchor{run_provenance(s,path,Some(anchor))}
}
unsafe extern "C" fn provenance(_:P,p:P){let s=state(p);let Some(path)=s.selected().and_then(|e|decode_path(&e))else{return};run_provenance(s,path,None)}
unsafe extern "C" fn provenance_with_key(_:P,p:P){let s=state(p);let Some(path)=s.selected().and_then(|e|decode_path(&e))else{return};
 unsafe{let d=gtk_file_chooser_native_new(c("Выберите доверенный публичный PEM-ключ").as_ptr(),s.win.get(),0,c("Проверить").as_ptr(),c("Отмена").as_ptr());let data=Box::into_raw(Box::new(KeyChoice{state:p,path})).cast();g_signal_connect_data(d,c("response").as_ptr(),key_chosen as P,data,Some(key_choice_drop),0);gtk_native_dialog_show(d)}
}
unsafe extern "C" fn metrics(_:P,p:P){let s=state(p);let v=serde_json::to_value(abyss_metrics::Metrics::default().snapshot(Path::new("/"))).unwrap_or_default();let sys=&v["system"];s.status(&format!("RAM свободно {:.2} ГиБ · диск {:.2} ГиБ",sys["ram_available"].as_u64().unwrap_or_default() as f64/1073741824.,sys["disk_available"].as_u64().unwrap_or_default() as f64/1073741824.))}
unsafe extern "C" fn close_main(_:P,p:P)->i32{let s=state(p);let timer=s.timer.replace(0);if timer!=0{unsafe{g_source_remove(timer);}}s.win.set(NONE);0}
unsafe extern "C" fn activate(app:P,p:P){let s=state(p);if !s.win.get().is_null(){unsafe{gtk_window_present(s.win.get())};return}
 unsafe{
 let win=gtk_application_window_new(app);s.win.set(win);connect(win,"close-request",close_main as P,p);gtk_window_set_title(win,c("(not)AI Files").as_ptr());gtk_window_set_default_size(win,920,650);
 let root=gtk_box_new(1,10);for margin in [gtk_widget_set_margin_start,gtk_widget_set_margin_end,gtk_widget_set_margin_top,gtk_widget_set_margin_bottom]{margin(root,12)};gtk_window_set_child(win,root);
 let navrow=gtk_box_new(0,6);button(navrow,"go-up-symbolic","Вверх",up as P,p);button(navrow,"go-home-symbolic","Домой",go_home as P,p);button(navrow,"view-refresh-symbolic","Обновить",refresh as P,p);let loc=gtk_entry_new();gtk_entry_set_placeholder_text(loc,c("Путь к папке").as_ptr());gtk_widget_set_hexpand(loc,1);connect(loc,"activate",go as P,p);s.location.set(loc);gtk_box_append(navrow,loc);button(navrow,"utilities-system-monitor-symbolic","Показатели",metrics as P,p);button(navrow,"document-properties-symbolic","Происхождение выбранного файла",provenance as P,p);button(navrow,"dialog-password-symbolic","Проверить с выбранным публичным PEM-ключом",provenance_with_key as P,p);gtk_box_append(root,navrow);
 let status=label("Локальная файловая система");gtk_widget_add_css_class(status,c("dim-label").as_ptr());s.status.set(status);gtk_box_append(root,status);
 let strip=gtk_box_new(0,6);let search_w=gtk_search_entry_new();gtk_search_entry_set_placeholder_text(search_w,c("Найти здесь").as_ptr());gtk_widget_set_hexpand(search_w,1);s.search.set(search_w);connect(search_w,"search-changed",search as P,p);gtk_box_append(strip,search_w);
 let labels=[c("Свежесть"),c("Алфавит"),c("Тип + алфавит")];let values=[labels[0].as_ptr(),labels[1].as_ptr(),labels[2].as_ptr(),ptr::null()];let sort=gtk_drop_down_new_from_strings(values.as_ptr());gtk_drop_down_set_selected(sort,match s.sort().as_str(){"name"=>1,"type"=>2,_=>0});connect(sort,"notify::selected",sort_changed as P,p);gtk_box_append(strip,sort);gtk_box_append(root,strip);
 let pane=gtk_paned_new(0);gtk_paned_set_position(pane,190);gtk_widget_set_vexpand(pane,1);gtk_box_append(root,pane);
 let sidebar=gtk_box_new(1,3);gtk_paned_set_start_child(pane,sidebar);
 for (kind,name) in [("overview","Обзор"),("all","Недавние"),("favorites","Избранное"),("documents","Документы"),("images","Изображения"),("videos","Видео"),("music","Музыка"),("archives","Архивы"),("apk","APK"),("artifacts","Артефакты"),("code","Код"),("other","Прочее")]{let b=gtk_button_new_with_label(c(name).as_ptr());gtk_widget_add_css_class(b,c("flat").as_ptr());let n=Box::into_raw(Box::new(Nav{state:p,kind:kind.into()})).cast();g_signal_connect_data(b,c("clicked").as_ptr(),nav as P,n,Some(drop_nav),0);gtk_box_append(sidebar,b)}
 let hidden=gtk_toggle_button_new_with_label(c("Скрытые файлы").as_ptr());gtk_toggle_button_set_active(hidden,s.settings.borrow().hidden as i32);connect(hidden,"toggled",hidden_toggle as P,p);gtk_box_append(sidebar,hidden);
 let start=gtk_toggle_button_new_with_label(c("Старт: недавние").as_ptr());gtk_toggle_button_set_active(start,(s.settings.borrow().start=="recent") as i32);connect(start,"toggled",start_toggle as P,p);gtk_box_append(sidebar,start);
 let model=gtk_string_list_new(ptr::null());s.model.set(model);let selection=gtk_single_selection_new(model);s.selection.set(selection);gtk_single_selection_set_autoselect(selection,0);gtk_single_selection_set_can_unselect(selection,1);let factory=gtk_signal_list_item_factory_new();connect(factory,"setup",setup as P,p);connect(factory,"bind",bind as P,p);connect(factory,"unbind",unbind as P,p);connect(factory,"teardown",unbind as P,p);let list=gtk_list_view_new(selection,factory);s.list.set(list);connect(list,"activate",activated as P,p);let drop=gtk_drop_target_new(gdk_file_list_get_type(),1);s.drop_target.set(drop);connect(drop,"drop",drop_files as P,p);gtk_widget_add_controller(list,drop);let scroll=gtk_scrolled_window_new();gtk_scrolled_window_set_child(scroll,list);gtk_paned_set_end_child(pane,scroll);
 let bar=gtk_box_new(0,6);for (icon,tip,action) in [("folder-new-symbolic","Новая папка",mkdir as P),("edit-copy-symbolic","Копировать",copy as P),("edit-cut-symbolic","Переместить",cut as P),("edit-paste-symbolic","Вставить",paste as P),("document-edit-symbolic","Переименовать",rename as P),("user-trash-symbolic","В корзину",trash as P),("starred-symbolic","Избранное",fav as P)]{button(bar,icon,tip,action,p)}gtk_box_append(root,bar);
 s.timer.set(g_timeout_add(20,tick,p));
 if let Some(path)=s.initial_folder.clone(){s.folder(path)}else if s.settings.borrow().start=="recent"{s.category("all",false,true)}else{s.overview()}gtk_window_present(win);
 // Explicit synthetic smoke mode only compiled into debug builds.
 #[cfg(debug_assertions)] if let Some(path)=std::env::var_os("NOTAI_NATIVE_QA_FOLDER"){s.folder(PathBuf::from(path));g_timeout_add(50,qa,p);}
 }
}
#[cfg(debug_assertions)]
unsafe extern "C" fn qa(p:P)->i32{let s=state(p);if s.busy.get(){return 1}if unsafe{gtk_widget_get_mapped(s.win.get())}==0{return 1}let n=s.visible.borrow().len();if n==0{return 1}
 if std::env::var_os("NOTAI_NATIVE_QA_PREVIEW").is_some(){
  let cache=s.cache.borrow();let image=cache.iter().any(|(p,v)|p.file_name().is_some_and(|n|n=="00-picture.png")&&v.has_image());
  let version=cache.iter().any(|(p,v)|p.file_name().is_some_and(|n|n=="01-report.html")&&v.version.as_deref()==Some("1.2.3"));
  if !image||!version{return 1}println!("Native preview: image decoded and provenance version 1.2.3");
 }
  if let Some(path)=std::env::var_os("NOTAI_NATIVE_QA_DND_SOURCE"){
  let path=PathBuf::from(path);let Some(folder)=s.selected_folder()else{return 1};let dst=folder.join("target").join(path.file_name().unwrap());
  if s.qa_stage.get()==0{
   let target=s.bound.borrow().values().find(|b|b.path==folder.join("target")).map(|b|b.row);
   let Some(target)=target else{return 1};let mut out=Point{x:0.,y:0.};let point=Point{x:15.,y:15.};
   if unsafe{gtk_widget_compute_point(target,s.list.get(),&point,&mut out)}==0{return 1}
   let Some(mut value)=files_value(&[path])else{return 1};let mut accepted=0i32;unsafe{g_signal_emit_by_name(s.drop_target.get(),c("drop").as_ptr(),&value as *const GValue,out.x as f64,out.y as f64,&mut accepted as *mut i32);g_value_unset(&mut value)};
   if accepted==0{eprintln!("native DnD fixture rejected");unsafe{g_application_quit(s.app)};return 0}
   s.qa_stage.set(1);return 1
  }
  if s.transfer_busy.get()||!dst.is_file(){return 1}
  if fs::read(&dst).ok()!=fs::read(&path).ok(){eprintln!("native DnD fixture mismatch");unsafe{g_application_quit(s.app)};return 0}
  println!("Native typed GTK drop: copied to target folder; original unchanged");
 }
 println!("NATIVE GTK mapped: {n} rows; in-process Rust, virtualized GTK ListView; {} bound rows",s.bound.borrow().len());unsafe{gtk_window_destroy(s.win.get());g_application_quit(s.app)};0}
fn main(){
 let args=std::env::args_os().skip(1).collect::<Vec<_>>();if args.len()==1&&args[0]=="--version"{println!("{}",env!("CARGO_PKG_VERSION"));return}let initial_folder=if args.len()==2&&args[0]=="--open"{Some(PathBuf::from(&args[1]))}else if !args.is_empty(){if let Err(e)=core::cli(args){eprintln!("{e}");std::process::exit(1)}return}else{None};
 unsafe{
 let app=gtk_application_new(c("org.abyss.NotAIFiles.Native").as_ptr(),32);
 let settings=fs::read(core::state().join("settings.json")).ok().and_then(|b|serde_json::from_slice(&b).ok()).unwrap_or_default();
 let(tx,rx)=mpsc::channel();let(preview_tx,preview_rx)=preview::workers();let boxed=Box::new(State{app,initial_folder,win:Cell::new(NONE),list:Cell::new(NONE),drop_target:Cell::new(NONE),model:Cell::new(NONE),selection:Cell::new(NONE),location:Cell::new(NONE),search:Cell::new(NONE),status:Cell::new(NONE),mode:RefCell::new(Mode::Overview),rows:RefCell::new(vec![]),visible:RefCell::new(vec![]),settings:RefCell::new(settings),clip:RefCell::new(None),generation:Cell::new(0),timer:Cell::new(0),bound:RefCell::new(HashMap::new()),cache:RefCell::new(HashMap::new()),pending:RefCell::new(HashSet::new()),preview_tx,preview_rx,tx,rx,busy:Cell::new(false),transfer_busy:Cell::new(false),ignore_search:Cell::new(false),qa_stage:Cell::new(0)});
 let p=Box::into_raw(boxed);connect(app,"activate",activate as P,p.cast());let rc=g_application_run(app,0,ptr::null_mut());let timer=(*p).timer.get();if timer!=0{g_source_remove(timer);}g_object_unref(app);drop(Box::from_raw(p));if rc!=0{std::process::exit(rc)}
 }
}

#[cfg(test)]
mod tests {
 use super::*;
 #[test]
 fn cross_filesystem_move_does_not_clobber() {
  // Fresh private fixtures; no source/destination from the user's folders.
  struct Guard(PathBuf);
  impl Drop for Guard{fn drop(&mut self){let _=fs::remove_dir_all(&self.0);}}
  let a=std::env::temp_dir().join(unique_temp("notai-cross-src"));
  let b=Path::new("/dev/shm").join(unique_temp("notai-cross-dst"));
  fs::DirBuilder::new().mode(0o700).create(&a).unwrap();
  let _ga=Guard(a.clone());
  if fs::DirBuilder::new().mode(0o700).create(&b).is_err(){return}
  let _gb=Guard(b.clone());
  if a.metadata().unwrap().dev()==b.metadata().unwrap().dev(){return}
  // Nested regular/empty folders, binary content and same-FS folder rename.
  fs::create_dir_all(a.join("tree/nested/empty")).unwrap();
  fs::write(a.join("tree/nested/data"),[0,255,17]).unwrap();
  safe_copy(&a.join("tree"),&b.join("tree")).unwrap();
  assert_eq!(fs::read(b.join("tree/nested/data")).unwrap(),[0,255,17]);
  assert!(b.join("tree/nested/empty").is_dir());
  assert!(safe_copy(&a.join("tree"),&b.join("tree")).is_err());
  assert!(safe_copy(&a.join("tree"),&a.join("tree/nested/recursive")).is_err());
  assert!(no_clobber_move(&a.join("tree"),&b.join("tree-cut")).is_err());
  assert!(a.join("tree/nested/data").is_file());
  assert!(!b.join("tree-cut").exists());
  no_clobber_move(&a.join("tree"),&a.join("renamed")).unwrap();
  fs::create_dir(a.join("linked")).unwrap();
  std::os::unix::fs::symlink(a.join("renamed"),a.join("linked/link")).unwrap();
  assert!(safe_copy(&a.join("linked"),&b.join("linked")).is_err());
  assert!(!b.join("linked").exists());
  assert_eq!(fs::read(a.join("renamed/nested/data")).unwrap(),[0,255,17]);
  assert!(!fs::read_dir(&b).unwrap().any(|e|e.unwrap().file_name().to_string_lossy().starts_with(".notai-tree")));
  fs::write(a.join("moved"),b"fixture moved").unwrap();
  no_clobber_move(&a.join("moved"),&b.join("moved")).unwrap();
  assert!(!a.join("moved").exists());
  assert_eq!(fs::read(b.join("moved")).unwrap(),b"fixture moved");
  fs::write(a.join("conflict"),b"source").unwrap();fs::write(b.join("conflict"),b"existing").unwrap();
  assert!(no_clobber_move(&a.join("conflict"),&b.join("conflict")).is_err());
  assert_eq!(fs::read(a.join("conflict")).unwrap(),b"source");assert_eq!(fs::read(b.join("conflict")).unwrap(),b"existing");
  assert_eq!(fs::read_dir(&a).unwrap().count(),3);assert_eq!(fs::read_dir(&b).unwrap().count(),3);
 }
}
