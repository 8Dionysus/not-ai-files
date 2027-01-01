#!/usr/bin/env python3
from pathlib import PurePosixPath
import hashlib,json,sys,tarfile,re
version=sys.argv[2]
root=f'notAI-Files-Fedora-{version}'
native=tuple(map(int,version.split("."))) >= (0,5,0)
expected={"launch","install-user.sh","notai-files.desktop","libabyss_provenance_core.so","provenance_native.py","abyss-provenance-core","PROVENANCE-CORE.md","artifact_presentation.py","notai-files-gtk","notai-files","PROVENANCE-CORE-RECEIPT.json","README.md","notai-files.svg"}
if native:expected-={"artifact_presentation.py","provenance_native.py"}
# Conservative owner paths and common high-entropy credentials. This is a bounded
# release check, not a universal secrets detector.
private=re.compile(rb'/home/[^/\0\r\n]{1,80}/(?:\.cargo|\.config|[A-Za-z0-9_.-]+)/|/abyss/[^/\0\r\n]{1,80}/|/srv/[^/\0\r\n]{1,80}/|-----BEGIN [A-Z ]*PRIVATE KEY-----|gh[pousr]_[A-Za-z0-9]{20,}|sk-(?:proj-|svcacct-)[A-Za-z0-9_-]{20,}|(?<![0-9])[0-9]{8,10}:[A-Za-z0-9_-]{35}(?![A-Za-z0-9_-])')
with tarfile.open(sys.argv[1]) as t:
    found={}
    for m in t.getmembers():
        p=PurePosixPath(m.name)
        assert (m.uid,m.gid)==(0,0) and m.uname in ("","root") and m.gname in ("","root"),"non-normalized archive metadata"
        assert not private.search(repr([m.name,m.pax_headers,m.linkname]).encode()),"private archive metadata"
        assert p.parts[0]==root and '..' not in p.parts and not p.is_absolute(),m.name
        if m.isdir():
            assert len(p.parts)==1,m.name
            continue
        assert m.isfile() and len(p.parts)==2 and p.name in expected and p.name not in found and m.size<100*1024*1024,m.name
        data=t.extractfile(m).read()
        assert not private.search(data),f"Potential private path or credential: {p.name}"
        found[p.name]=(m.mode,data)
    assert set(found)==expected,found.keys()
    r=json.loads(found["PROVENANCE-CORE-RECEIPT.json"][1])
    assert r["core"]=="abyss-provenance-core" and r["version"]=="0.2.0" and r["abi"]==1
    assert r.get("source_revision")=="c6d4df5071b1fce8d946e894e26c16bb3c1906d0" and r.get("mode")=="source-rebuild-remapped"
    assert r.get("source_archive_sha256") in {None,"18d1c069784deac49107bbe5f0f2c9687b00bcf7f77240f73cba5d72422fd0a8"}
    pins={"abyss-provenance-core":"cabd9b7dc7b3760a93cb26ae91a4c6ae1fff33854e5c57cb04855f3f134844fe","libabyss_provenance_core.so":"182c97c89aec42611ed28888998eee6b264986fd340672a483de0a201917b310"}
    assert r["sha256"]==pins
    for name,digest in pins.items():assert hashlib.sha256(found[name][1]).hexdigest()==digest,name
    for name in (("notai-files-gtk" if native else "notai-files"),"abyss-provenance-core","libabyss_provenance_core.so"):
        mode,elf=found[name]
        # ELF 64-bit little endian, e_machine EM_X86_64.
        assert mode&0o111 and elf[:6]==b'\x7fELF\x02\x01' and elf[18:20]==b'\x3e\x00',name
    for name in ("launch","notai-files-gtk","install-user.sh","notai-files"):assert found[name][0]&0o111,name
    if native:
        assert found["notai-files"][1]==found["launch"][1] and b"exec \"$base/notai-files-gtk\"" in found["launch"][1]
        assert b"libpython" not in found["notai-files-gtk"][1].lower()
print(f'Fedora {version}: exact {len(expected)}-file archive, x86_64 ELF and pinned provenance core verified')
