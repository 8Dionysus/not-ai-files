#!/usr/bin/env python3
"""Compare real prior 0.2 parser and native 0.3 ABI on synthetic HTML fixtures."""
import importlib.util, pathlib,tempfile,subprocess,time,math,json,sys
from artifact_presentation import Cache
from provenance_native import presentation
def summary(xs):
 xs=sorted(xs)
 return {f"p{p}_ms":round(xs[math.ceil(len(xs)*p/100)-1],4) for p in (50,95,99)}|{"n":len(xs)}
def timed(call,items):
 times=[]
 for p in items:
  t=time.perf_counter_ns();call(p);times.append((time.perf_counter_ns()-t)/1e6)
 return summary(times)
with tempfile.TemporaryDirectory(prefix="notai-bench-") as tmp:
 root=pathlib.Path(tmp)
 old=root/"previous.py";old.write_bytes(subprocess.check_output(["git","show","d9a6455:artifact_presentation.py"]))
 spec=importlib.util.spec_from_file_location("old",old);m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)
 files=[]
 for i in range(256):
  p=root/f"a{i:03}.html";p.write_text('<head><meta name="abyss:version" content="1.2.3"><meta name="abyss:kind" content="dashboard"></head>'+("<p>sample</p>"*1024))
  files.append(p)
 for p in files[:8]:m.inspect(p);presentation(p)
 oldcache=m.Cache();newcache=Cache()
 for p in files:assert m.inspect(p)==presentation(p)["fields"]
 result={"scope":"Fedora synthetic 256 warm-OS-cache HTML files, explicit static metadata; no GTK render/network; one in-process operation per sample",
  "python_0.2_parse":timed(m.inspect,files),"rust_0.2_abi_parse":timed(presentation,files),
  "cold_python_0.2_cache":timed(oldcache.get,files),"cold_rust_0.3_cache":timed(newcache.get,files),
  "warm_python_0.2_cache":timed(oldcache.get,files),"warm_rust_0.3_cache":timed(newcache.get,files)}
 print(json.dumps(result,indent=2))
