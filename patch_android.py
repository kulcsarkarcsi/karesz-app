#!/usr/bin/env python3
"""Az `npx cap add android` után futtatandó: engedélyek, natív plugin, ikonok, Health Connect.
Használat: python3 scripts/patch_android.py [--no-steps]"""
import os, re, shutil, sys, glob

NO_STEPS = '--no-steps' in sys.argv
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
AND = os.path.join(ROOT, 'android')
PKG_DIR = os.path.join(AND, 'app/src/main/java/hu/eletpuzzle/app')
MAIN = os.path.join(AND, 'app/src/main')

def rd(p): return open(p, encoding='utf-8').read()
def wr(p, s):
    os.makedirs(os.path.dirname(p), exist_ok=True)
    open(p, 'w', encoding='utf-8').write(s)

# 1) natív fájlok
os.makedirs(PKG_DIR, exist_ok=True)
for old in glob.glob(os.path.join(PKG_DIR, '*')):
    if os.path.basename(old).startswith('MainActivity'):
        os.remove(old)
shutil.copy(os.path.join(ROOT, 'native/MainActivity.java'), PKG_DIR)
shutil.copy(os.path.join(ROOT, 'native/LifeNativePlugin.java' if NO_STEPS else 'native/LifeNativePlugin.kt'), PKG_DIR)

# 2) minSdk
vg = os.path.join(AND, 'variables.gradle')
if os.path.exists(vg):
    s = rd(vg); s = re.sub(r'minSdkVersion\s*=\s*\d+', 'minSdkVersion = 26', s); wr(vg, s)

# 3) manifest
mf = os.path.join(MAIN, 'AndroidManifest.xml')
m = rd(mf)
perms = ['android.permission.POST_NOTIFICATIONS', 'android.permission.SCHEDULE_EXACT_ALARM',
         'android.permission.VIBRATE', 'android.permission.RECEIVE_BOOT_COMPLETED']
if not NO_STEPS: perms.append('android.permission.health.READ_STEPS')
add = ''.join('    <uses-permission android:name="%s" />\n' % p for p in perms if p not in m)
if not NO_STEPS and 'com.google.android.apps.healthdata' not in m:
    add += '    <queries><package android:name="com.google.android.apps.healthdata" /></queries>\n'
if 'WRITE_EXTERNAL_STORAGE' not in m:
    add += '    <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" android:maxSdkVersion="28" />\n'
m = m.replace('</manifest>', add + '</manifest>')
m = m.replace('<application', '<application android:allowBackup="true"', 1) if 'allowBackup' not in m else re.sub(r'android:allowBackup="[^"]*"', 'android:allowBackup="true"', m)
if not NO_STEPS and 'ACTION_SHOW_PERMISSIONS_RATIONALE' not in m:
    m = m.replace('</activity>', '''    <intent-filter><action android:name="androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE" /></intent-filter>
        </activity>
        <activity-alias android:name="ViewPermissionUsageActivity" android:exported="true"
            android:targetActivity=".MainActivity" android:permission="android.permission.START_VIEW_PERMISSION_USAGE">
            <intent-filter><action android:name="android.intent.action.VIEW_PERMISSION_USAGE" />
            <category android:name="android.intent.category.HEALTH_PERMISSIONS" /></intent-filter>
        </activity-alias>''', 1)
wr(mf, m)

# 4) FileProvider útvonalak
wr(os.path.join(MAIN, 'res/xml/file_paths.xml'), '''<?xml version="1.0" encoding="utf-8"?>
<paths xmlns:android="http://schemas.android.com/apk/res/android">
    <cache-path name="cache" path="." />
    <external-path name="external" path="." />
    <files-path name="files" path="." />
</paths>
''')

# 5) Kotlin + Health Connect függőségek (óvatosan: a sablon verziótól függ)
if not NO_STEPS:
    top = os.path.join(AND, 'build.gradle'); t = rd(top)
    mm = re.search(r"com\.android\.tools\.build:gradle:(\d+)", t)
    agp_major = int(mm.group(1)) if mm else 99
    print('AGP főverzió:', agp_major)
    app = os.path.join(AND, 'app/build.gradle'); a = rd(app)
    if agp_major < 9:
        # régi AGP: kell a Kotlin plugin
        if 'kotlin-gradle-plugin' not in t:
            t = re.sub(r'(buildscript\s*\{.*?dependencies\s*\{)', r"\1\n        classpath 'org.jetbrains.kotlin:kotlin-gradle-plugin:2.0.21'", t, count=1, flags=re.S)
            wr(top, t)
        if 'kotlin-android' not in a and 'org.jetbrains.kotlin.android' not in a:
            a = "apply plugin: 'kotlin-android'\n" + a if a.lstrip().startswith('apply') else a + "\napply plugin: 'kotlin-android'\n"
    # új AGP (9+): beépített Kotlin-támogatás van, nem kell plugin
    if 'connect-client' not in a:
        a += """
dependencies {
    implementation 'androidx.health.connect:connect-client:1.1.0'
    implementation 'org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1'
}
"""
    wr(app, a)

# diagnosztika: a build naplóban látszik, mit módosítottunk
for f in ('build.gradle', 'app/build.gradle', 'variables.gradle'):
    p = os.path.join(AND, f)
    if os.path.exists(p):
        print('=====', f, '====='); print(rd(p))

# 6) ikonok (sárga háttér, fekete puzzle) a PWA ikonból
try:
    from PIL import Image
    src = os.path.join(ROOT, 'www/icon-512.png')
    if os.path.exists(src):
        im = Image.open(src).convert('RGBA')
        for d, sz in {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}.items():
            r = im.resize((sz, sz), Image.LANCZOS)
            for n in ('ic_launcher.png', 'ic_launcher_round.png', 'ic_launcher_foreground.png'):
                p = os.path.join(MAIN, 'res/mipmap-' + d, n)
                if os.path.isdir(os.path.dirname(p)): r.save(p)
        for f in glob.glob(os.path.join(MAIN, 'res/mipmap-anydpi-v26/*.xml')): os.remove(f)
except Exception as e:
    print('ikon kihagyva:', e)
print('patch kész', '(lépésszám nélkül)' if NO_STEPS else '')
