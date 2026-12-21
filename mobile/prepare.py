"""Apply GateVPN to the pinned GPL OpenVPN for Android skeleton, from repo root."""
from pathlib import Path
import shutil
import xml.etree.ElementTree as ET
root = Path("engine/main")
src = root / "src"
gradle = root / "build.gradle.kts"
g = gradle.read_text().replace("minSdk = 21", '''minSdk = 24
        applicationId = "com.gatevpn.client"
        ndk { abiFilters.add("arm64-v8a") }''').replace("isEnable = true","isEnable = false").replace("isUniversalApk = true","isUniversalApk = false")
gradle.write_text(g)
# Bionic provides basename since API 23. Disable OpenVPN's compatibility shim.
config = src/"main/cpp/openvpn-config/config.h"
config.write_text("#define HAVE_BASENAME 1\n" + config.read_text())
service=src/"main/java/de/blinkt/openvpn/core/OpenVPNService.java"
service.write_text(service.read_text().replace('getPackageName() + ".activities.MainActivity"', '"de.blinkt.openvpn.GateActivity"'))
ns='http://schemas.android.com/apk/res/android'
ET.register_namespace("android",ns)
ET.register_namespace("tools","http://schemas.android.com/tools")
a='{'+ns+'}'
manifest=src/'main/AndroidManifest.xml'
tree=ET.parse(manifest)
m=tree.getroot()
for p in list(m.findall("uses-permission")):
    if p.get(a+"name").split(".")[-1] in ("QUERY_ALL_PACKAGES","READ_EXTERNAL_STORAGE","RECEIVE_BOOT_COMPLETED"):
        m.remove(p)
app=m.find("application")
app.set(a+'label','GateVPN')
app.set(a+'allowBackup','false')
app.set(a+'usesCleartextTraffic','false')
for k in ('icon','roundIcon'): app.set(a+k,'@drawable/gate_icon')
for node in app:
    if node.get(a+"name","").startswith(('.api.', '.LaunchVPN','.OnBootReceiver')) or node.tag=='activity-alias':
        node.set(a+"exported","false")
act=ET.SubElement(app,'activity',{a+'name':'.GateActivity',a+'theme':'@android:style/Theme.Material.NoActionBar',a+'exported':'true'})
i=ET.SubElement(act,'intent-filter')
ET.SubElement(i,'action',{a+'name':'android.intent.action.MAIN'})
ET.SubElement(i,'category',{a+'name':'android.intent.category.LAUNCHER'})
tree.write(manifest,encoding='utf-8')
dest=src/'skeleton/java/de/blinkt/openvpn'
dest.mkdir(exist_ok=True,parents=True)
for p in Path("mobile").glob("*.java"): shutil.copy(p,dest)
icon=src/'main/res/drawable/gate_icon.xml'
icon.write_text("""<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="96dp" android:height="96dp" android:viewportWidth="96" android:viewportHeight="96">
<path android:fillColor="#092032" android:pathData="M0,0h96v96h-96z"/>
<path android:fillColor="#65F2D1" android:pathData="M48,12L79,25V47Q78,71 48,85Q18,71 17,47V25Z"/>
<path android:fillColor="#092032" android:pathData="M48,26L66,34V41H56V39L48,36L36,41V54L48,63L56,57V54H47V46H66V61L48,74L27,59V34Z"/></vector>""")
assets=src/'main/assets'
assets.mkdir(exist_ok=True)
shutil.copy("engine/doc/LICENSE.txt",assets/'openvpn-license.txt')
shutil.copy("data/servers.json",assets/'seed.json')
