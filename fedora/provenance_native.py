"""Thin ABI 1 binding and opt-in local signature verification for Rust provenance core 0.2.

No presentation parser here. No registry access, network, credentials, signing,
or implicit trust anchors.
"""
import ctypes, json, os, pathlib, stat, subprocess, tempfile, threading

BASE=pathlib.Path(__file__).resolve().parent
LIBNAME="libabyss_provenance_core.so"
BINNAME="abyss-provenance-core"
SOURCE_MAX=350*1024*1024
ENVELOPE_MAX=4*1024*1024
_guard=threading.Lock()
_engine=None

def _path(name,env):
    override=os.environ.get(env)
    return pathlib.Path(override).resolve() if override else BASE/name

def _regular_stamp(p):
    try:
        m=p.lstat()
        if stat.S_ISREG(m.st_mode):
            return (m.st_dev,m.st_ino,m.st_mode,m.st_size,m.st_mtime_ns,m.st_ctime_ns)
    except OSError:
        pass
    return None

def _engine_library():
    global _engine
    with _guard:
        if _engine is None:
            lib=ctypes.CDLL(str(_path(LIBNAME,"NOTAI_FILES_PROVENANCE_LIB")))
            lib.abyss_provenance_abi_version.argtypes=[]
            lib.abyss_provenance_abi_version.restype=ctypes.c_uint32
            if lib.abyss_provenance_abi_version()!=1:
                raise RuntimeError("Unsupported provenance ABI")
            lib.abyss_provenance_inspect_json.argtypes=[ctypes.c_char_p,ctypes.c_size_t]
            lib.abyss_provenance_inspect_json.restype=ctypes.c_void_p
            lib.abyss_provenance_free_json.argtypes=[ctypes.c_void_p]
            lib.abyss_provenance_free_json.restype=None
            _engine=lib
        return _engine

def presentation(path):
    """Call the exact Rust policy engine in process. Missing/invalid inputs fail closed."""
    p=pathlib.Path(path)
    stamp=_regular_stamp(p)
    if stamp is None:return {"fields":{},"conflicts":[],"evidence":[]}
    lib=_engine_library()
    b=os.fsencode(os.path.abspath(p))
    r=lib.abyss_provenance_inspect_json(b,len(b))
    if not r:raise RuntimeError("Provenance engine returned no result")
    try:
        result=json.loads(ctypes.string_at(r))
    finally:
        lib.abyss_provenance_free_json(r)
    if not result.get("ok") or _regular_stamp(p)!=stamp:
        return {"fields":{},"conflicts":[],"evidence":[]}
    record=result["result"]
    return {"fields":record["fields"],"conflicts":record["conflicts"],"evidence":record["evidence"]}

def read_regular(p,limit):
    """Read one exact, non-symlink regular file, bounded before and during read."""
    flags=os.O_RDONLY|os.O_CLOEXEC|os.O_NOFOLLOW|os.O_NONBLOCK
    try:
        fd=os.open(p,flags)
        with os.fdopen(fd,"rb") as f:
            before=os.fstat(f.fileno())
            if not stat.S_ISREG(before.st_mode) or before.st_size>limit:return None
            data=f.read(limit+1)
            after=os.fstat(f.fileno())
            if len(data)>limit or (before.st_ino,before.st_size,before.st_mtime_ns,before.st_ctime_ns)!=(after.st_ino,after.st_size,after.st_mtime_ns,after.st_ctime_ns):return None
            return data
    except OSError:return None

def _verify(args,anchor):
    cmd=[str(_path(BINNAME,"NOTAI_FILES_PROVENANCE_CLI")),"verify",*map(str,args)]
    if anchor is not None:cmd.extend(["--trusted-public-key",str(anchor)])
    try:
        r=subprocess.run(cmd,capture_output=True,text=True,timeout=20,check=False)
    except (OSError,subprocess.TimeoutExpired):
        return {"status":"engine_unavailable"}
    if r.returncode:
        msg=r.stderr.lower()
        if "missing html carrier" in msg or "no png passport" in msg:status="missing"
        elif "subject hash mismatch" in msg:status="stale_or_tampered_source"
        elif "signature invalid" in msg or "key identity mismatch" in msg:status="tampered_signature"
        elif "untrusted signing key" in msg:status="untrusted_key"
        elif "exceeds bounds" in msg or "oversized" in msg:status="too_large"
        else:status="invalid_passport"
        return {"status":status}
    try:v=json.loads(r.stdout)
    except (ValueError,TypeError):return {"status":"engine_unavailable"}
    if v.get("signature")!="valid" or not v.get("source_verified"):return {"status":"invalid_passport"}
    trusted=bool(v.get("key_trusted_explicitly")) and anchor is not None
    return {"status":"verified_key_and_source" if trusted else "valid_unanchored",
            "source_hash":v.get("source_hash"),"embedded":bool(v.get("embedded"))}

def inspect_selected(path,trusted_key=None):
    """Explicit selected-asset inspection. Anchor is an explicitly chosen PEM, never auto-discovered."""
    p=pathlib.Path(path).absolute()
    stamp=_regular_stamp(p)
    if stamp is None:return {"status":"unavailable","fields":{},"checks":[]}
    if stamp[3]>SOURCE_MAX:return {"status":"too_large","fields":{},"checks":[]}
    try:declared=presentation(p)
    except (OSError,RuntimeError,ValueError):return {"status":"engine_unavailable","fields":{},"checks":[]}
    fields=declared["fields"]
    checks=[]
    # Four exact-name portable sidecar candidates, without stem or shared-manifest ambiguity.
    # Only envelope classification is performed here; Rust handles signatures and source hashes.
    with tempfile.TemporaryDirectory(prefix="notai-verify-") as tmp:
        t=pathlib.Path(tmp);anchor=None
        if trusted_key is not None:
            b=read_regular(pathlib.Path(trusted_key),1024)
            if not b or not b.startswith(b"-----BEGIN PUBLIC KEY-----"):return {"status":"invalid_anchor","fields":fields,"checks":[]}
            anchor=t/"explicit-anchor.pem";anchor.write_bytes(b)
        for i,suffix in enumerate((".passport.json",".provenance.json",".artifact.json",".signed.json")):
            side=p.with_name(p.name+suffix)
            if not side.exists() and not side.is_symlink():continue
            side_stamp=_regular_stamp(side)
            raw=read_regular(side,ENVELOPE_MAX)
            if raw is None:
                checks.append({"source":suffix,"status":"unsafe_or_oversized_sidecar"})
                continue
            try:o=json.loads(raw)
            except (ValueError,UnicodeError,RecursionError):
                checks.append({"source":suffix,"status":"invalid_passport"});continue
            if not isinstance(o,dict):continue
            if "entry" in o and o["entry"]!=p.name:
                checks.append({"source":suffix,"status":"wrong_entry"});continue
            if o.get("schema")!="abyss.signed-passport/1":
                if isinstance(o.get("observation"),dict):
                    checks.append({"source":suffix,"status":"unsupported_legacy"})
                continue
            copy=t/f"envelope-{i}.json";copy.write_bytes(raw)
            result=_verify([copy,"--source",p],anchor)
            if _regular_stamp(side)!=side_stamp:result={"status":"stale_sidecar"}
            checks.append({"source":suffix,**result})
        if p.suffix.lower() in (".html",".png"):
            embedded=_verify([p,"--embedded"],anchor)
            if embedded["status"]!="missing":
                checks.append({"source":"embedded",**embedded})
    if _regular_stamp(p)!=stamp:
        return {"status":"stale_or_tampered_source","fields":{},"checks":[]}
    # Multiple checks are kept separate, no false overall trusted badge.
    status="checks" if checks else ("declared" if fields else "missing")
    return {"status":status,"fields":fields,"conflicts":declared["conflicts"],"checks":checks}
