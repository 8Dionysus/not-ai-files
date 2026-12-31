import pathlib,subprocess,sys,time,re,xml.etree.ElementTree as ET
adb,serial=sys.argv[1:]
evidence=pathlib.Path('qa/pull-refresh/evidence')
def run(*args):
    return subprocess.check_output([adb,'-s',serial,*map(str,args)],text=True)
def tree():
    out=run('exec-out','uiautomator','dump','/dev/tty')
    return ET.fromstring(out[out.index('<?xml'):out.rindex('</hierarchy>')+12])
def counter(r,v):
    expected=f'refresh={r} vault={v}'
    for _ in range(8):
        if any(n.get('text')==expected for n in tree().iter('node')):
            print('PASS:',expected,flush=True);return
        time.sleep(.2)
    raise AssertionError(expected+' not seen')
def tap(text):
    for n in tree().iter('node'):
        if n.get('text')==text:
            a,b,c,d=map(int,re.findall(r'\d+',n.get('bounds')))
            run('shell','input','tap',(a+c)//2,(b+d)//2);time.sleep(.4);return
    raise AssertionError(text)
def shot(name):
    (evidence/(name+'.png')).write_bytes(subprocess.check_output([adb,'-s',serial,'exec-out','screencap','-p']))
def drag(y1,y2,duration=450,shotname=None):
    args=[adb,'-s',serial,'shell','input','swipe','500',str(y1),'500',str(y2),str(duration)]
    if shotname:
        p=subprocess.Popen(args,stdout=subprocess.DEVNULL)
        time.sleep(duration/1000*.85)
        shot(shotname)
        p.wait()
    else:subprocess.check_call(args,stdout=subprocess.DEVNULL)
    time.sleep(.8)
counter(0,0)
drag(500,650);counter(0,0)
drag(500,1050,1200,'short-pull');counter(1,0)
drag(500,1800,1700,'deep-pull');counter(1,1)
# Scroll away, then cross top during same continuous gesture: must not trigger.
drag(1600,900);drag(500,1800);counter(1,1)
# At top now: grid still shares gesture logic; click mode.
tap('LIST');drag(500,1050);counter(2,1)
tap('DEEP ON');drag(500,1800,1700,'no-vault-pull');counter(3,1)
if any(n.get('text')=='GESTURE ENABLED' for n in tree().iter('node')):
    tap('GESTURE ENABLED');drag(500,1800);counter(3,1);print('PASS: disabled gesture',flush=True)
print('PASS: short / deep / short below threshold / starts away from top / grid / callback absent',flush=True)
