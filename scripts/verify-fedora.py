#!/usr/bin/env python3
from pathlib import PurePosixPath
import hashlib,json,sys,tarfile
version=sys.argv[2]
root=f'notAI-Files-Fedora-{version}'
expected={"launch","install-user.sh","notai-files.desktop","libabyss_provenance_core.so","provenance_native.py","abyss-provenance-core","PROVENANCE-CORE.md","artifact_presentation.py","notai-files-gtk","notai-files","PROVENANCE-CORE-RECEIPT.json","README.md","notai-files.svg"}
with tarfile.open(sys.argv[1]) as t:
    found={}
    for m in t.getmembers():
        p=PurePosixPath(m.name)
        assert p.parts[0]==root and '..' not in p.parts and not p.is_absolute(),m.name
        if m.isdir():
            assert len(p.parts)==1,m.name
            continue
        assert m.isfile() and len(p.parts)==2 and p.name in expected and p.name not in found and m.size<100*1024*1024,m.name
        found[p.name]=(m.mode,t.extractfile(m).read())
    assert set(found)==expected,found.keys()
    r=json.loads(found["PROVENANCE-CORE-RECEIPT.json"][1])
    assert r["core"]=="abyss-provenance-core" and r["version"]=="0.2.0" and r["abi"]==1
    assert r["archive_sha256"]=="18d1c069784deac49107bbe5f0f2c9687b00bcf7f77240f73cba5d72422fd0a8" or (r["archive_sha256"] is None and r.get("source_revision")=="c6d4df5071b1fce8d946e894e26c16bb3c1906d0" and r.get("mode")=="source-rebuild-exact-binary-match")
    pins={"abyss-provenance-core":"756619cb3ef287834c110dc021591a63cfa370a7479ccf8eea14327fa81cb66e","libabyss_provenance_core.so":"46abc7efe15d7d1db0a733302a0209002cc2acba23a69235915e2b4d98c0d71e"}
    assert r["sha256"]==pins
    for name,digest in pins.items():assert hashlib.sha256(found[name][1]).hexdigest()==digest,name
    for name in ("notai-files","abyss-provenance-core","libabyss_provenance_core.so"):
        mode,elf=found[name]
        # ELF 64-bit little endian, e_machine EM_X86_64.
        assert mode&0o111 and elf[:6]==b'\x7fELF\x02\x01' and elf[18:20]==b'\x3e\x00',name
    for name in ("launch","notai-files-gtk","install-user.sh"):assert found[name][0]&0o111,name
print(f'Fedora {version}: exact 13-file archive, x86_64 ELF and pinned provenance core verified')
