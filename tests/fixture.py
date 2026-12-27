"""Controlled one-shot on-device integration check; only its own newly named synthetic image is ever queried/removed."""
from pathlib import Path
import subprocess as sp,time,uuid,hashlib,sys,re,os,shutil,argparse
from PIL import Image,ImageDraw
root=Path(__file__).resolve().parent.parent
if not __debug__: raise RuntimeError("Run without -O; the fixture uses assertions")
parser=argparse.ArgumentParser(description='Send a synthetic camera image via an active PhotoPaste connection. Replaces the receiving clipboard.')
parser.add_argument('--serial', required=True, help='Target from adb devices')
args=parser.parse_args()
adb=shutil.which('adb') or os.environ.get('ADB')
if not adb: parser.error("Put adb on PATH or set ADB to its full path")
target=args.serial
def dev(*args):
    return sp.check_output([adb,'-s',target,*args],encoding='utf8',errors='replace',timeout=10).strip()
def sh(cmd):return dev('shell',cmd)
assert dev('get-state')=='device'
assert 'isForeground=true' in sh('dumpsys activity services io.github.yll0423.photopaste')
assert 'CONNECTED LIVE' in (Path(os.environ['LOCALAPPDATA'])/'PhotoPaste/Data/status.txt').read_text() or 'PHOTO_OK' in (Path(os.environ['LOCALAPPDATA'])/'PhotoPaste/Data/status.txt').read_text()
name='PPTEST_'+uuid.uuid4().hex+'.jpg'
local=root/'build'/name
path='/sdcard/DCIM/Camera/'+name
assert sh('test ! -e '+path+' && echo CLEAR')=='CLEAR'
im=Image.new('RGB',(3900,2400),(16,62,56))
draw=ImageDraw.Draw(im)
draw.rounded_rectangle((130,130,1250,1250),radius=110,fill=(189,243,145))
draw.line((335,666,551,883,999,438),fill=(16,62,56),width=74)
for y in [440,760,1080,1400,1720]:draw.rectangle((1640,y,3430,y+65),fill=(190,228,211))
ex=Image.Exif()
ex[274]=6
im.save(local,quality=96,exif=ex)
digest=hashlib.sha256(local.read_bytes()).hexdigest()
def mine():return sh('sha256sum '+path).split()[0]==digest
def find():
    r=sh('content query --uri content://media/external_primary/images/media --projection _id:_size:relative_path:generation_added --where "_display_name=\''+name+'\'"')
    return r
try:
    print('creating one generated diagnostic photo',time.strftime('%X'),flush=True)
    dev('push',str(local),path)
    assert mine()
    sh('am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://'+path)
    time.sleep(.45)
    print('test row only:',find(),flush=True)
    for n in range(16):
        s=(Path(os.environ['LOCALAPPDATA'])/'PhotoPaste/Data/status.txt').read_text().strip()
        if n%4==0:print(s,flush=True)
        if 'PHOTO_OK WLAN 1' in s and (Path(os.environ['LOCALAPPDATA'])/'PhotoPaste/Data/status.txt').stat().st_mtime>local.stat().st_mtime:
            print('confirmed',s,flush=True);break
        time.sleep(.35)
    else: raise RuntimeError('PhotoPaste did not confirm the camera fixture')
finally:
    if mine():
        row=find()
        mid=re.search(r'_id=(\d+),',row)
        if mid and 'relative_path=DCIM/Camera/' in row:
            print(sh('content delete --uri content://media/external_primary/images/media/'+mid[1]+' --where "_display_name=\''+name+'\'"'))
        if sh('test -e '+path+' && echo EXISTS || echo MISSING')=='EXISTS' and mine():
            sh('rm -- '+path)
            sh('am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file://'+path)
        print('removed own fixture',sh('test ! -e '+path+' && echo OK'))
    if local.is_file() and hashlib.sha256(local.read_bytes()).hexdigest()==digest:local.unlink()
