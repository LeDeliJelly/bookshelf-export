"""Build the separate native-format Bookshelf Export application."""
from pathlib import Path
import os, re, shutil, subprocess, zipfile
import xml.etree.ElementTree as ET
ROOT=Path(__file__).resolve().parent
PROJECT=ROOT.parent
APP=Path(os.environ.get('BOOKSHELF_DECODED_APP', PROJECT/'app-v2'))
SDK=Path(os.environ.get('ANDROID_BUILD_TOOLS', Path.home()/'Projects/peqdb-live/.tools/android-16'))
ANDROID_JAR=Path(os.environ.get('ANDROID_JAR', Path.home()/'Projects/peqdb-live/.tools/android-36/android.jar'))
ECJ=Path(os.environ.get('ECJ_JAR', Path.home()/'Projects/peqdb-live/.tools/ecj.jar'))
APKTOOL=Path(os.environ.get('APKTOOL_JAR', PROJECT/'tools/apktool_3.0.3.jar'))
NATIVE_LIBS=Path(os.environ.get('ANDROID_NATIVE_LIBS', PROJECT/'tools/android-libs'))
BUILD=ROOT/'build';BUILD.mkdir(exist_ok=True)
PACKAGE='local.yul.bookshelfexport';OLD='com.vitalsource.bookshelf'
A='{http://schemas.android.com/apk/res/android}'
ET.register_namespace('android',A[1:-1]);ET.register_namespace('app','http://schemas.android.com/apk/res-auto')

def run(*args):subprocess.run([str(x) for x in args],check=True)

config=APP/'apktool.yml'
config.write_text(re.sub(r'(?m)^(  minSdkVersion:) \d+',r'\1 29',config.read_text()))

tree=ET.parse(APP/'AndroidManifest.xml');manifest=tree.getroot();manifest.set('package',PACKAGE)
application=manifest.find('application');application.set(A+'label','Bookshelf Export')
# Keep the tested Android configuration for native PDF stream access.
application.set(A+'debuggable','true')
application.set(A+'extractNativeLibs','true')
for n in manifest.iter():
    for key in ['authorities','permission','readPermission','writePermission']:
        if n.get(A+key,'').startswith(OLD):n.set(A+key,n.get(A+key).replace(OLD,PACKAGE,1))
    if n.tag in ['permission','uses-permission'] and n.get(A+'name','').startswith(OLD):
        n.set(A+'name',n.get(A+'name').replace(OLD,PACKAGE,1))
    for intent in list(n.findall('intent-filter')):
        if any(x.get(A+'name')=='android.intent.action.VIEW' for x in intent.findall('action')):n.remove(intent)
login=next(x for x in application.findall('activity') if x.get(A+'name')==OLD+'.Views.LoginActivity')
login.set(A+'label','Bookshelf Export')
intent=ET.SubElement(login,'intent-filter')
ET.SubElement(intent,'action',{A+'name':'android.intent.action.VIEW'})
for category in ['DEFAULT','BROWSABLE']:ET.SubElement(intent,'category',{A+'name':'android.intent.category.'+category})
ET.SubElement(intent,'data',{A+'scheme':'vbk'})
tree.write(APP/'AndroidManifest.xml',encoding='utf-8',xml_declaration=True)

reader=APP/'smali_classes2/com/vitalsource/bookshelf/Views/ReaderActivity.smali'
s=reader.read_text();hook='    invoke-static {p0}, Llocal/yul/bookshelfexport/ExportController;->install(Landroid/app/Activity;)V'
if hook not in s:
    start=s.index('.method protected onResume()V');stop=s.index('.end method',start)
    block=s[start:stop];needle='    invoke-super {p0}, Landroidx/fragment/app/o;->onResume()V'
    assert needle in block;block=block.replace(needle,needle+'\n\n'+hook,1);s=s[:start]+block+s[stop:];reader.write_text(s)
pause_hook='    invoke-static {p0}, Llocal/yul/bookshelfexport/ExportController;->readerPaused(Landroid/app/Activity;)V'
s=reader.read_text()
if pause_hook not in s:
    start=s.index('.method protected onPause()V');stop=s.index('.end method',start)
    block=s[start:stop];block=re.sub(r'(    \.locals \d+\n)',r'\1\n'+pause_hook+'\n',block,count=1)
    reader.write_text(s[:start]+block+s[stop:])
rv=APP/'smali_classes2/com/vitalsource/learnkit/ReaderView.smali';s=rv.read_text()
def add_book_hook(m):
    block=m.group(0);hook='    invoke-static {p0, p1}, Llocal/yul/bookshelfexport/ExportController;->onBook(Landroid/view/View;Ljava/lang/Object;)V'
    if hook not in block:block=re.sub(r'(    \.locals \d+\n)',r'\1\n'+hook+'\n',block,count=1)
    return block
s=re.sub(r'\.method public loadBook\([^\n]+\n.*?\.end method',add_book_hook,s,flags=re.S);rv.write_text(s)

for name in ['library_grid_item_view.xml','library_list_item_view.xml']:
    p=APP/'res/layout'/name;tree=ET.parse(p);root=tree.getroot()
    if not any(x.tag=='local.yul.bookshelfexport.ExportButton' for x in root.iter()):
        parents={child:parent for parent in root.iter() for child in parent}
        title=next(x for x in root.iter() if x.get(A+'id')=='@id/title')
        row=parents[title]
        button=ET.Element('local.yul.bookshelfexport.ExportButton',{
            A+'layout_width':'wrap_content',A+'layout_height':'44dp',A+'layout_marginLeft':'11dp',
            A+'layout_marginRight':'11dp',A+'layout_marginTop':'6dp',A+'layout_marginBottom':'6dp',
            A+'text':'Download original',A+'focusable':'true'})
        row.insert(list(row).index(title)+1,button)
        tree.write(p,encoding='utf-8',xml_declaration=True)

for name in ['full_width_cover_view.xml','short_width_cover_view.xml','dynamic_cover_view.xml']:
    p=APP/'res/layout'/name;tree=ET.parse(p);root=tree.getroot()
    if not any(x.tag=='local.yul.bookshelfexport.ExportButton' for x in root.iter()):
        ET.SubElement(root,'local.yul.bookshelfexport.ExportButton',{
            A+'layout_width':'wrap_content',A+'layout_height':'44dp',A+'layout_marginTop':'6dp',
            A+'layout_marginBottom':'6dp',A+'text':'Download original',A+'focusable':'true'})
        tree.write(p,encoding='utf-8',xml_declaration=True)

native=BUILD/'libbookshelfexport.so'
run('clang','--target=aarch64-linux-android28','-fuse-ld=lld','-shared','-fPIC','-O2','-fno-stack-protector','-mno-outline-atomics','-nostdlib',
    '-I'+str(ROOT/'native/include'),ROOT/'native/export.c','-L'+str(NATIVE_LIBS),
    '-Wl,-z,defs','-Wl,-soname,libbookshelfexport.so','-Wl,-z,max-page-size=16384','-l:libc.so','-l:libdl.so','-o',native)
shutil.copyfile(native,APP/'lib/arm64-v8a/libbookshelfexport.so')
classes=BUILD/'classes';classes.mkdir(exist_ok=True)
sources=sorted((ROOT/'src').rglob('*.java'))
run('java','-jar',ECJ,'-1.8','-proc:none','-nowarn','-encoding','UTF-8',
    '-bootclasspath',ANDROID_JAR,'-d',classes,*sources)
jar=BUILD/'export-classes.jar'
with zipfile.ZipFile(jar,'w') as z:
    for p in classes.rglob('*.class'):z.write(p,p.relative_to(classes))
dex=BUILD/'dex';dex.mkdir(exist_ok=True)
run(SDK/'d8','--lib',ANDROID_JAR,'--min-api','29','--output',dex,jar)
unsigned=BUILD/'bookshelf-export-unsigned.apk'
run('java','-jar',APKTOOL,'b',APP,'-o',unsigned)
shutil.copyfile(dex/'classes.dex',BUILD/'classes3.dex')
subprocess.run(['zip','-q',str(unsigned),'classes3.dex'],cwd=BUILD,check=True)
aligned=BUILD/'bookshelf-export-aligned.apk';run(SDK/'zipalign','-f','-P','16','4',unsigned,aligned)
key=Path(os.environ.get('BOOKSHELF_SIGNING_KEY', ROOT/'development.keystore'))
if not key.exists():
    run('keytool','-genkeypair','-keystore',key,'-storepass','local-export-only','-keypass','local-export-only',
        '-alias','bookshelf-export','-keyalg','RSA','-keysize','2048','-validity','3650','-dname','CN=Personal Bookshelf Export')
    key.chmod(0o600)
dist=PROJECT/'dist';dist.mkdir(exist_ok=True);apk=dist/'bookshelf-export.apk'
run('java','--enable-native-access=ALL-UNNAMED','-jar',SDK/'lib/apksigner.jar','sign','--ks',key,
    '--ks-pass','pass:local-export-only','--out',apk,aligned)
run('java','--enable-native-access=ALL-UNNAMED','-jar',SDK/'lib/apksigner.jar','verify',apk)
print('BUILT:',apk,flush=True)
