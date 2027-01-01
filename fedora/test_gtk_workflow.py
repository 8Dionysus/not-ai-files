"""Mapped GTK regression. Run only in an isolated virtual display.

Real GTK widgets, GLib main loop, core subprocess, typed GTK DnD signals.
This does not synthesise an OS pointer drag or assert physical desktop visuals.
No fixtures outside temporary scratch or the supplied test HOME.
"""
import importlib.machinery,importlib.util,pathlib,tempfile,time,os
from PIL import Image
assert os.environ.get("NOTAI_FILES_GTK_QA")=="1", "Use isolated virtual display"
assert os.environ.get("NOTAI_FILES_CORE"), "Use the test binary"
root=pathlib.Path(__file__).resolve().parent
loader=importlib.machinery.SourceFileLoader("notai_workflow",str(root/"notai-files-gtk"))
spec=importlib.util.spec_from_loader(loader.name,loader);mod=importlib.util.module_from_spec(spec);loader.exec_module(mod)
Gtk,GLib,Gdk,Gio=mod.Gtk,mod.GLib,mod.Gdk,mod.Gio
def walk(widget):
    yield widget
    child=widget.get_first_child()
    while child:
        yield from walk(child)
        child=child.get_next_sibling()
context=GLib.MainContext.default()
def wait(fn,label):
    deadline=time.monotonic()+8
    while time.monotonic()<deadline:
        while context.pending():context.iteration(False)
        if fn():return
        time.sleep(.015)
    raise AssertionError(label)
def names(w):
    return [x.entry["name"] for x in walk(w.list) if isinstance(x,Gtk.ListBoxRow)]
def row(w,name):
    return next(x for x in walk(w.list) if isinstance(x,Gtk.ListBoxRow) and x.entry["name"]==name)
def image(r):
    return next(x for x in walk(r) if isinstance(x,Gtk.Image))
def files(*paths):
    return Gdk.FileList.new_from_list([Gio.File.new_for_path(str(p)) for p in paths])

with tempfile.TemporaryDirectory() as tmp:
    d=pathlib.Path(tmp);src=d/"source";dst=src/"destination";src.mkdir();dst.mkdir()
    mod.STATE=d/"state";os.environ["NOTAI_FILES_STATE"]=str(mod.STATE)
    pic=src/"picture.png";Image.new("RGBA",(96,48),(255,0,0,255)).save(pic)
    corrupt=src/"bad.png";corrupt.write_bytes(b"not an image")
    item=src/"document.txt";item.write_text("source fixture")
    artifact=src/"report.html";artifact.write_text('<head><meta name="abyss:version" content="1.2.3"></head>')
    symlink=src/"alias";symlink.symlink_to(dst)
    app=mod.App();assert app.register(None)
    w=mod.Window(app);w.present();wait(w.get_mapped,"window didn't map")
    w.location.set_text(str(src));w.location.emit("activate")
    wait(lambda: not w.busy and "picture.png" in names(w),"folder navigation")
    wait(lambda:image(row(w,"picture.png")).get_storage_type()!=Gtk.ImageType.ICON_NAME,"raster thumbnail missing")
    assert image(row(w,"bad.png")).get_storage_type()==Gtk.ImageType.ICON_NAME
    wait(lambda:any(isinstance(x,Gtk.Label) and x.get_text()=="1.2.3" and x.get_visible() for x in walk(w.list)),"version badge")
    # Change pixels then refresh; cache stat/content invalidation checked directly.
    old=mod.PHOTO_CACHE.get(pic);Image.new("RGBA",(96,48),(0,255,0,255)).save(pic)
    assert old!=mod.PHOTO_CACHE.get(pic)
    w.search.set_text("picture");w.search.emit("search-changed")
    wait(lambda:names(w)==["picture.png"],"local search")
    w.sort_control.set_selected(1)
    wait(lambda:not w.busy,"sort")
    assert w.search.get_text()=="picture" and names(w)==["picture.png"]
    w.search.set_text("");w.search.emit("search-changed")
    wait(lambda:"destination" in names(w),"clear search")
    wait(lambda:row(w,"destination").get_height()>0,"allocated folder")
    # Native drag source declares COPY, and produces a typed FileList provider.
    r=row(w,"document.txt");controllers=r.observe_controllers()
    drag=next(controllers.get_item(i) for i in range(controllers.get_n_items()) if isinstance(controllers.get_item(i),Gtk.DragSource))
    provider=drag.emit("prepare",2.0,2.0)
    assert provider is not None and provider.ref_formats().contain_gtype(Gdk.FileList)
    assert drag.get_actions()==Gdk.DragAction.COPY
    # Typed drop signal against actual mapped ListBox / allocated row coordinate.
    folder=row(w,"destination")
    y=folder.get_allocation().y+folder.get_height()/2
    assert w.list.get_row_at_y(int(y))==folder
    assert w.drop_target.emit("drop",files(item),20.0,y)
    wait(lambda:not w.transfer_busy,"copy")
    assert (dst/item.name).read_bytes()==item.read_bytes()
    assert not list(dst.glob(".notai-copy-*"))
    # Repeat, existing destination intact with distinct content.
    (dst/item.name).write_text("existing fixture")
    assert w.drop_target.emit("drop",files(item),20.0,y)
    wait(lambda:not w.transfer_busy,"conflict")
    assert (dst/item.name).read_text()=="existing fixture"
    assert "Уже существует" in w.status.get_text()
    assert not list(dst.glob(".notai-copy-*"))
    assert not w.drop_target.emit("drop",Gdk.FileList.new_from_list([Gio.File.new_for_uri("sftp://invalid.example/not-local.txt")]),20.0,y)
    # Ordinary file selection and favorite transition uses the real widgets.
    w.list.select_row(row(w,"picture.png"));w.toggle_fav();w.favorites()
    assert names(w)==["picture.png"]
    w.navigate(str(dst));wait(lambda:not w.busy and names(w)==["document.txt"],"destination navigation")
    w.up();wait(lambda:not w.busy and "destination" in names(w),"parent navigation")
    # Preflight conflict race still cannot replace a destination; no temp remains.
    other=src/"other.txt";other.write_text("new fixture")
    with mod.CopyTarget(str(dst),[str(other)]) as target:
        (dst/other.name).write_text("racing destination")
        try:target.copy(str(other))
        except FileExistsError:pass
        else:raise AssertionError("Destination clobbered")
    assert (dst/other.name).read_text()=="racing destination"
    assert not list(dst.glob(".notai-copy-*"))
    try:
        with mod.CopyTarget(str(dst),[str(symlink)]):pass
    except ValueError:pass
    else:raise AssertionError("Symlink source accepted")
    try:
        with mod.CopyTarget(str(symlink),[str(other)]):pass
    except OSError:pass
    else:raise AssertionError("Symlink destination accepted")
    # Scroll through a synthetic large picture folder. Verify non-visible row
    # receives its decoded thumbnail only after the viewport moves to it.
    gallery=d/"gallery";gallery.mkdir()
    for i in range(100):Image.new("RGB",(96,48),(i,30,30)).save(gallery/f"image-{i:03}.png")
    w.navigate(str(gallery));wait(lambda:not w.busy and len(names(w))==100,"gallery listing")
    wait(lambda:image(row(w,"image-000.png")).get_storage_type()!=Gtk.ImageType.ICON_NAME,"first gallery thumbnail")
    first_jobs=len(w.artifact_jobs)
    assert first_jobs<=24, "eager decoding exceeded viewport bound"
    assert image(row(w,"image-099.png")).get_storage_type()==Gtk.ImageType.ICON_NAME
    adj=w.scroller.get_vadjustment();adj.set_value(adj.get_upper()-adj.get_page_size())
    wait(lambda:image(row(w,"image-099.png")).get_storage_type()!=Gtk.ImageType.ICON_NAME,"lazy scrolled thumbnail")
    assert len(w.artifact_jobs)<100
    print(f"100-photo fixture: {first_jobs} preview submissions before scroll, {len(w.artifact_jobs)} after scrolling to end")
    w.destroy()
print("PASS: mapped GTK Wayland window, native thumbnails/fallback, badge, search+sort, typed drag source/drop, copy/no-clobber/remote rejection, favorite and parent navigation")
