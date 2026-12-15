"""Build signed Android APK. Set ANDROID_HOME, JAVA_HOME, ANDROID_NDK_HOME and put gomobile + gobind in PATH."""
from pathlib import Path
import os,re,subprocess as sp,shutil,zipfile,secrets,tempfile,sys
root=Path(__file__).resolve().parent
os.chdir(root)
sdk=Path(os.environ.get('ANDROID_HOME','D:/Android'))
bt=sdk/'build-tools/36.0.0'
android=next(p/'android.jar' for p in (sdk/'platforms/android-36.1',sdk/'platforms/android-36') if (p/'android.jar').exists())
def public_build_info(lib):
    # gomobile embeds its absolute replace path in both Go build-info copies,
    # even when built with -trimpath. Keep the field length and ELF offsets.
    def relative(match):
        size=len(match.group(1))
        return b'=>\t'+b'.'+b'/'*(size-5)+b'core'+b'\t(devel)'
    return re.sub(rb'(?m)^=>\t((?:[A-Za-z]:[\\/]|/)[^\r\n\t]*[\\/]core)\t\(devel\)',relative,lib)
def run(*args,cwd=root):
    sp.run(list(map(str,args)),cwd=cwd,check=True)
def tool(s):
    return bt/(s+('.bat' if s in ['apksigner','d8'] else '.exe') if os.name=='nt' else s)
if '--cached' not in sys.argv:
    run('gomobile','bind','-target=android/arm64','-androidapi','26','-tags=with_gvisor,cmfa','-trimpath','-ldflags=-s -w -buildid=','-o','../mobile.aar','.',cwd=root/'core')
out=Path(os.environ.get('ORBIT_OUT',root/'dist')).resolve()
out.mkdir(exist_ok=True,parents=True)
sign=Path(os.environ.get('ORBIT_SIGN',root.parent/'orbit-private')).resolve()
sign.mkdir(exist_ok=True,parents=True,mode=0o700)
key=sign/'orbit.p12'
password=sign/'pass'
if not password.exists() and not key.exists():password.write_text(secrets.token_urlsafe(32))
os.environ['ORBIT_PASSWORD']=password.read_text().strip()
if not key.exists():
    run('keytool','-genkeypair','-alias','orbit','-keystore',key,'-storetype','PKCS12','-storepass:env','ORBIT_PASSWORD','-keyalg','RSA','-keysize','3072','-validity','10000','-dname','CN=Orbit Android')
emulator='--emulator' in sys.argv
apk=out/('orbit-test.apk' if emulator else 'Miclash-2.1.0-beta4-arm64.apk')
with tempfile.TemporaryDirectory(dir=root.parent) as tmp:
    p=Path(tmp)
    for d in ['src','classes','dex']:(p/d).mkdir()
    aar=zipfile.ZipFile('emulator.aar' if emulator else 'mobile.aar')
    aar.extract('classes.jar',p)
    aapt=tool('aapt2')
    run(aapt,'compile','--dir','android/res','-o',p/'res.zip')
    run(aapt,'link','-I',android,'--manifest','android/AndroidManifest.xml','-A','android/assets','--java',p/'src','-o',p/'app.apk',p/'res.zip')
    run('javac','-encoding','UTF-8','-source','8','-target','8','-classpath',os.pathsep.join([str(android),str(p/'classes.jar')]),'-d',p/'classes',*Path('android/src').rglob('*.java'),*(p/'src').rglob('*.java'))
    run('jar','cf',p/'app.jar','-C',p/'classes','.')
    run(tool('d8'),'--min-api','26','--lib',android,'--output',p/'dex',p/'app.jar',p/'classes.jar')
    with zipfile.ZipFile(p/'app.apk','a') as z:
        z.write(p/'dex/classes.dex','classes.dex',compress_type=zipfile.ZIP_DEFLATED)
        for n in aar.namelist():
            if n.startswith('jni/') and n.endswith('.so'):z.writestr('lib/'+n[4:],public_build_info(aar.read(n)),compress_type=zipfile.ZIP_DEFLATED)
    run(tool('zipalign'),'-P','16','-f','4',p/'app.apk',p/'aligned.apk')
    run(tool('apksigner'),'sign','--ks',key,'--ks-pass','env:ORBIT_PASSWORD','--v4-signing-enabled','false','--out',apk,p/'aligned.apk')
    run(tool('apksigner'),'verify','--verbose',apk)
    run(tool('zipalign'),'-c','-P','16','4',apk)
    print(apk,apk.stat().st_size)
