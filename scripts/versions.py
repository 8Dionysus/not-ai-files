#!/usr/bin/env python3
from pathlib import Path
import re, sys, tomllib
root=Path(__file__).resolve().parents[1]
gradle=(root/'android/телефон/build.gradle.kts').read_text()
def android_str(k):
    m=re.search(r'^\s*'+k+r'\s*=\s*"([^"]+)"',gradle,re.M)
    if not m:raise SystemExit('Missing '+k)
    return m.group(1)
def android_num(k):
    m=re.search(r'^\s*'+k+r'\s*=\s*(\d+)\s*$',gradle,re.M)
    if not m:raise SystemExit('Missing '+k)
    return m.group(1)
values={'android':android_str('versionName'),'android-code':android_num('versionCode'),'android-package':android_str('applicationId'),'fedora':tomllib.loads((root/'fedora/Cargo.toml').read_text())['package']['version']}
for k in sys.argv[1:]:
    print(values[k])
