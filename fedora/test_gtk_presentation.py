"""Construct a hidden native GTK window with synthetic file row; never present it."""
import importlib.machinery,importlib.util,pathlib,tempfile,time,os
root=pathlib.Path(__file__).resolve().parent
loader=importlib.machinery.SourceFileLoader("notai_gtk",str(root/"notai-files-gtk"))
spec=importlib.util.spec_from_loader(loader.name,loader);mod=importlib.util.module_from_spec(spec);loader.exec_module(mod)
Gtk,GLib=mod.Gtk,mod.GLib
with tempfile.TemporaryDirectory() as tmp:
 p=pathlib.Path(tmp)/"fixture.html";p.write_text('<head><meta name="abyss:version" content="1.2.3"><meta name="abyss:kind" content="report"></head>')
 mod.STATE=pathlib.Path(tmp)/"state";app=mod.App();assert app.register(None)
 w=mod.Window(app);assert not w.get_visible();w.clear()
 w.add_row({"name":p.name,"path_hex":os.fsencode(p).hex(),"parent":tmp,"kind":"artifacts","is_dir":False,"is_symlink":False,"modified":0,"bytes":p.stat().st_size})
 def walk(widget):
    yield widget
    node=widget.get_first_child()
    while node:
        yield from walk(node)
        node=node.get_next_sibling()
 context=GLib.MainContext.default();deadline=time.monotonic()+5
 while time.monotonic()<deadline:
    while context.pending():context.iteration(False)
    badge=[x for x in walk(w.list) if isinstance(x,Gtk.Label) and x.get_text()=="1.2.3" and x.get_visible()]
    if badge:break
    time.sleep(.01)
 assert badge,"Missing native version badge"
 assert "не проверена" in badge[0].get_tooltip_text()
 assert any(isinstance(x,Gtk.Image) and x.get_pixel_size()==40 for x in walk(w.list))
 assert not w.get_visible()
 w.destroy()
print("PASS: native GTK row receives actual Rust ABI metadata + 40px glyph + explicit unverified badge, window never presented")
