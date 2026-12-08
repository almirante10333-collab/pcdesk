import os, re, shutil, sys

wl, ov = sys.argv[1], sys.argv[2]

def rd(p):
    with open(p, encoding="utf-8") as f:
        return f.read()

def wr(p, s):
    with open(p, "w", encoding="utf-8") as f:
        f.write(s)

# 1) Kotlin no build raiz
p = os.path.join(wl, "build.gradle")
s = rd(p)
if "kotlin-gradle-plugin" not in s:
    s = s.replace("classpath 'com.android.tools.build:gradle:",
                  "classpath 'org.jetbrains.kotlin:kotlin-gradle-plugin:1.9.24'\n        classpath 'com.android.tools.build:gradle:", 1)
assert "kotlin-gradle-plugin" in s, "nao achei o classpath do AGP em build.gradle"
wr(p, s)

# 2) Kotlin no modulo app, sem minificar
p = os.path.join(wl, "app", "build.gradle")
s = rd(p)
if "kotlin-android" not in s:
    s = s.replace("apply plugin: 'com.android.application'", "apply plugin: 'com.android.application'\napply plugin: 'kotlin-android'", 1)
    s = re.sub(r"android \{(\r?\n)", r"android {\1    kotlinOptions { jvmTarget = '1.8' }\1", s, count=1)
s = s.replace("minifyEnabled true", "minifyEnabled false")
assert "kotlin-android" in s and "kotlinOptions" in s, "falhou ao ligar o Kotlin em app/build.gradle"
wr(p, s)

# 3) Manifesto: nosso app vira o icone principal
p = os.path.join(wl, "app", "src", "main", "AndroidManifest.xml")
s = rd(p)
s = re.sub(r'\s*<category android:name="android.intent.category.LAUNCHER"\s*/>', "", s)
act = '''<activity android:name="com.iuu.pcdesk.MainActivity"
            android:exported="true"
            android:label="PC Desk"
            android:icon="@mipmap/pcdesk_icon"
            android:theme="@android:style/Theme.DeviceDefault.NoActionBar.Fullscreen"
            android:screenOrientation="sensorLandscape"
            android:windowSoftInputMode="adjustNothing"
            android:configChanges="orientation|screenSize|keyboardHidden|smallestScreenSize|screenLayout">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        '''
i = s.index("<activity")
s = s[:i] + act + s[i:]
if "ACCESS_FINE_LOCATION" not in s:
    s = s.replace("<application", '<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION"/>\n\n    <application', 1)
s = s.replace("<application", '<application\n        android:usesCleartextTraffic="true"', 1)
assert "com.iuu.pcdesk.MainActivity" in s
wr(p, s)

# 5) Botoes de jogo dentro da janela do jogo
p = os.path.join(wl, "app", "src", "main", "java", "com", "winlator", "XServerDisplayActivity.java")
s = rd(p)
for a, b in (("private void showInputControls(", "public void showInputControls("),
             ("private void hideInputControls(", "public void hideInputControls(")):
    assert a in s, "nao achei: " + a
    s = s.replace(a, b)
hook = "rootView.addView(inputControlsView);"
assert s.count(hook) == 1, "nao achei o ponto onde os controles sao adicionados"
s = s.replace(hook, hook + "\n        com.iuu.pcdesk.GameControls.attach(this, rootView, inputControlsView, inputControlsManager, xServerView, touchpadView);")
wr(p, s)

# 6) fechar o jogo pela barra do PC Desk
p = os.path.join(wl, "app", "src", "main", "java", "com", "winlator", "XServerDisplayActivity.java")
s = rd(p)
assert "private void exit()" in s, "nao achei exit()"
s = s.replace("private void exit()", "public void exit()")
wr(p, s)

# 7) janela do jogo: forca as janelas do jogo a ocupar a moldura (nao encolhem nem tremem)
p = os.path.join(wl, "app", "src", "main", "java", "com", "winlator", "XServerDisplayActivity.java")
s = rd(p)
old = 'renderer.setForceWindowsFullscreen(shortcut != null && shortcut.getExtra("forceFullscreen", "0").equals("1"));'
assert s.count(old) == 1, "nao achei setForceWindowsFullscreen"
s = s.replace(old, "renderer.setForceWindowsFullscreen(true);")
wr(p, s)

# 4) Copia os arquivos do PCDesk por cima
n = 0
for root, _, files in os.walk(ov):
    rel = os.path.relpath(root, ov)
    for f in files:
        dst = os.path.join(wl, rel, f)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        shutil.copy2(os.path.join(root, f), dst)
        n += 1
print("ok:", n, "arquivos copiados")
