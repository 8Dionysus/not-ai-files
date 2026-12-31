import base64,json,os,pathlib,re,subprocess as sp,tempfile,time,xml.etree.ElementTree as E,struct,zlib
SERIAL="emulator-5576"; A=[os.environ.get("POLKA_TEST_ADB","adb"),"-s",SERIAL]
def adb(*a):return sp.check_output(A+list(a),text=True,stderr=sp.STDOUT)
def wait(predicate,timeout=90):
    start=time.time()
    while time.time()-start<timeout:
        try:
            if predicate():return
        except Exception:pass
        time.sleep(.6)
    raise RuntimeError("timeout")
def nodes():
    adb("shell","uiautomator","dump","/sdcard/window.xml")
    return list(E.fromstring(adb("shell","cat","/sdcard/window.xml")).iter("node"))
def labels():return [n.get("text") for n in nodes()]+[n.get("content-desc") for n in nodes()]
def tap(label):
    ns=nodes()
    for item in ns:
        if label in (item.get("text"),item.get("content-desc")):
            x1,y1,x2,y2=map(int,re.findall(r"\d+",item.get("bounds")));adb("shell","input","tap",str((x1+x2)//2),str((y1+y2)//2));time.sleep(.5);return
    raise RuntimeError("missing "+label)
def snap(name):
    with open("qa/"+name+".png","wb") as f:sp.run(A+["exec-out","screencap","-p"],stdout=f,check=True)
wait(lambda:adb("shell","getprop","sys.boot_completed").strip()=="1",180)
adb("shell","input","keyevent","82")
assert adb("shell","getprop","ro.kernel.qemu").strip()=="1"
apk=next(pathlib.Path("телефон/build/outputs/apk/debug").glob("*.apk"))
print(adb("install","-r",str(apk)),flush=True)
pkg="work.maister.polka.local"
adb("shell","appops","set","--uid",pkg,"MANAGE_EXTERNAL_STORAGE","allow")
with tempfile.TemporaryDirectory() as tmp:
 p=pathlib.Path(tmp)
 def fixture(name,head="",suffix=""):
    (p/name).write_text("<!doctype html><html><head>"+head+"</head><body>QA fixture only</body></html>"+suffix)
 fixture("report.html","<title>Report</title>")
 (p/"report.html.artifact.json").write_text(json.dumps({"artifact_id":"report-qa","version":"1.2.3","kind":"report","icon":"icon.png"}))
 fixture("Meta.html",'<meta name="abyss:version" content="3.0"><meta name="abyss:kind" content="dashboard">')
 fixture("Unversioned-v99.html","<title>Not version metadata</title>")
 fixture("script.html",'<script>let x=\'<meta name="abyss:version" content="9.9">\';</script><!-- <head><meta name="abyss:version" content="8.8"> -->')
 claim={"schema":"abyss.signed-passport/1","observation":{"artifact_id":"sha256:"+("a"*64),"presentation":{"version":"7.1","kind":"slides"}}}
 fixture("carrier.html",suffix="\n<!-- AbyssProvenance:v1:"+base64.b64encode(json.dumps(claim).encode()).decode()+" -->\n")
 (p/"scene.gltf").write_text('{"asset":{"version":"2.0"}}')
 (p/"scene.gltf.artifact.json").write_text(json.dumps({"version":"2.4","kind":"model","preview":"../unsafe.png"}))
 def chunk(t,d):return struct.pack(">I",len(d))+t+d+struct.pack(">I",zlib.crc32(t+d)&0xffffffff)
 (p/"icon.png").write_bytes(b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",64,64,8,2,0,0,0))+chunk(b"IDAT",zlib.compress((b"\0"+bytes([56,140,220])*64)*64))+chunk(b"IEND",b""))
 adb("shell","mkdir","-p","/sdcard/Download/ArtifactQA")
 for f in sorted(p.iterdir()):adb("push",str(f),"/sdcard/Download/ArtifactQA/")
adb("shell","am","start","-n",pkg+"/.MainActivity")
wait(lambda: "Обзор" in labels(),30)
for _ in range(6):
    matches=[n for n in nodes() if n.get("text")=="Download"]
    if matches:
        coords=list(map(int,re.findall(r"\d+",matches[0].get("bounds"))))
        if coords[1]>180 and coords[3]<1750:break
    adb("shell","input","swipe","450","1550","450","500","450")
    time.sleep(.4)
snap("overview-before-download")
tap("Download")
time.sleep(1.0)
print("Download UI:",labels(),flush=True)
snap("download-after-tap")
wait(lambda:"ArtifactQA" in labels(),30);tap("ArtifactQA")
wait(lambda:"report.html" in labels(),20)
def all_versions():
    v=labels()
    return all(any(x in str(k) for k in v) for x in ["1.2.3","3.0","7.1","2.4"])
wait(all_versions,30)
values=labels();print("Visible declared version labels:",[v for v in values if v and "Заявленная версия" in v],flush=True)
assert not any(v and ("Заявленная версия: 9.9" in v or "Заявленная версия: 8.8" in v or "Заявленная версия: 99" in v) for v in values)
snap("artifact-versions-list")
print("PASS: sidecar explicit, HTML meta, carrier envelope, model; filename/script false version denied; unsafe image path does not crash",flush=True)
