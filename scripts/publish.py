#!/usr/bin/env python3
"""Local, guarded GitHub prerelease publisher. Signed APK keys stay local."""
from __future__ import annotations
import argparse, hashlib, json, os, pathlib, re, shutil, subprocess, tempfile
P=pathlib.Path
def run(*argv, cwd=None):
    p=subprocess.run(argv,cwd=cwd,text=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
    if p.returncode: raise RuntimeError(f"{argv[0]} {argv[1]} failed (exit {p.returncode}): {p.stderr.strip()[:400]}")
    return p.stdout.strip()
def digest(p): 
    with p.open('rb') as f:return hashlib.file_digest(f,'sha256').hexdigest()
def git(*a):return run("git",*a)
def gh(*a):return run("gh",*a)
def cert_tool():
    p=shutil.which('apksigner')
    if p:return p
    for env in ('ANDROID_SDK_ROOT','ANDROID_HOME'):
        if os.environ.get(env):
            paths=sorted((P(os.environ[env])/'build-tools').glob('*/apksigner'),reverse=True)
            if paths:return str(paths[0])
    raise RuntimeError("apksigner not in PATH or configured Android SDK")
def verify_apk(path,pin):
    if not pin or not re.fullmatch('[0-9a-f]{64}',pin):raise RuntimeError("APK certificate SHA-256 pin required")
    out=run(cert_tool(),'verify','--print-certs',str(path))
    found=re.findall(r'certificate SHA-256 digest:\s*([0-9a-fA-F]{64})',out)
    if len(found)!=1 or found[0].lower()!=pin:raise RuntimeError("APK signature pin mismatch")
def verify_release(repo,tag,assets,checksums):
    with tempfile.TemporaryDirectory(prefix="abyss-release-verify-") as td:
        gh('release','download',tag,'-R',repo,'-D',td)
        dest=P(td)
        expected={x.name:digest(x) for x in assets};expected[checksums.name]=digest(checksums)
        if {x.name for x in dest.iterdir()} != set(expected):raise RuntimeError("Release contains unexpected/missing files")
        for name,sha in expected.items():
            if digest(dest/name)!=sha:raise RuntimeError("Download SHA mismatch: "+name)
def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--repo',required=True);ap.add_argument('--tag',required=True);ap.add_argument('--title',required=True)
    ap.add_argument('--notes',required=True,type=P);ap.add_argument('--asset',required=True,type=P,action='append')
    ap.add_argument('--apk-cert');ap.add_argument('--publish',action='store_true')
    ap.add_argument('--stable',action='store_true',help='Explicitly mark stable; otherwise preview')
    a=ap.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9_-]+/[A-Za-z0-9_.-]+',a.repo):raise RuntimeError("Invalid repository")
    if not re.fullmatch(r'(?:[A-Za-z0-9]+-)*v[0-9]+\.[0-9]+(?:\.[0-9]+)?(?:-[A-Za-z0-9.]+)?',a.tag):raise RuntimeError("Invalid release tag")
    if not a.title.strip() or len(a.title)>128:raise RuntimeError("Invalid title")
    notes=a.notes.resolve()
    if not notes.is_file() or not 0<notes.stat().st_size<32768:raise RuntimeError("Notes required, max 32 KiB")
    assets=[p.resolve(strict=True) for p in a.asset]
    if len({x.name for x in assets})!=len(assets):raise RuntimeError("Duplicate asset names")
    for p in assets:
        if not p.is_file() or not p.stat().st_size or p.name=='SHA256SUMS' or not re.fullmatch(r'[A-Za-z0-9_.-]+',p.name):raise RuntimeError("Invalid asset name/file")
        if p.suffix=='.apk':verify_apk(p,a.apk_cert)
    head=git('rev-parse','HEAD')
    if git('status','--porcelain'):raise RuntimeError("Source checkout must be clean and committed")
    with tempfile.TemporaryDirectory(prefix="abyss-release-") as td:
        tmp=P(td);sums=tmp/'SHA256SUMS'
        sums.write_text(''.join(f"{digest(p)}  {p.name}\n" for p in assets))
        print(f"source={head} repo={a.repo} tag={a.tag} preview={not a.stable}")
        print(sums.read_text(),end='')
        if not a.publish:print("CHECKED_LOCAL: no network writes");return
        # Require exact authenticated repository and an already-pushed source commit.
        remote=git('remote','get-url','origin')
        valid={f'https://github.com/{a.repo}',f'https://github.com/{a.repo}.git',f'git@github.com:{a.repo}.git'}
        if remote not in valid:raise RuntimeError("origin mismatch")
        branch=git('branch','--show-current')
        if not branch: raise RuntimeError("Detached source head")
        remote_head=git('ls-remote','origin',f'refs/heads/{branch}').split()
        if not remote_head or remote_head[0]!=head:raise RuntimeError("Push validated branch before release")
        # No tag replacement; no draft/release overwrite.
        tagref=git('ls-remote','origin',f'refs/tags/{a.tag}',f'refs/tags/{a.tag}^{{}}')
        if tagref:
            refs={line.split()[0] for line in tagref.splitlines()}
            if head not in refs:raise RuntimeError("Remote tag points at different commit")
        else:
            try:local=git('rev-parse','--verify',f'refs/tags/{a.tag}^{{commit}}')
            except RuntimeError:local=None
            if local is not None and local!=head:raise RuntimeError("Local tag points at different commit")
            if local is None:git('tag',a.tag,head)
            git('push','origin',f'refs/tags/{a.tag}')
        # GitHub API explicitly returns 404 for absent releases; other errors stop.
        result=subprocess.run(['gh','release','view',a.tag,'-R',a.repo,'--json','isDraft,isPrerelease,url'],text=True,capture_output=True)
        if result.returncode==0:
            info=json.loads(result.stdout)
            if info['isPrerelease']==a.stable:raise RuntimeError('Existing release preview/stable mismatch')
            verify_release(a.repo,a.tag,assets,sums)
            if info['isDraft']:
                gh('release','edit',a.tag,'-R',a.repo,'--draft=false')
                print('VERIFIED_AND_PUBLISHED_DRAFT')
            else:print('ALREADY_PUBLISHED_VERIFIED')
            info=json.loads(gh('release','view',a.tag,'-R',a.repo,'--json','url,isDraft,isPrerelease'))
            if info['isDraft'] or info['isPrerelease']==a.stable:raise RuntimeError('Published release settings differ')
            print(info['url'])
            return
        if not re.search(r'release not found|HTTP 404',result.stderr,re.I):raise RuntimeError("Could not safely establish absence of release")
        flags=['--draft','--verify-tag','--title',a.title,'--notes-file',str(notes)]
        if not a.stable:flags.append('--prerelease')
        gh('release','create',a.tag,'-R',a.repo,*flags,*map(str,assets),str(sums))
        verify_release(a.repo,a.tag,assets,sums)
        gh('release','edit',a.tag,'-R',a.repo,'--draft=false')
        info=json.loads(gh('release','view',a.tag,'-R',a.repo,'--json','url,isDraft,isPrerelease'))
        if info['isDraft'] or info['isPrerelease']==a.stable:raise RuntimeError("Published release settings differ")
        print('PUBLISHED_VERIFIED',info['url'])
if __name__=='__main__':
    try:main()
    except (RuntimeError,ValueError,OSError) as e:raise SystemExit(str(e))
