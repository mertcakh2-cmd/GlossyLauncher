#!/usr/bin/env bash
# Takes Amethyst's own CI-built APK (the engine), adds the Glossy UI, renames, re-icons and re-signs it.
set -euo pipefail
ROOT=$PWD
W=$ROOT/work; rm -rf "$W"; mkdir -p "$W/dl" "$ROOT/out"; cd "$W"

BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -n1)
PLAT=$(ls -d "$ANDROID_HOME"/platforms/android-* | sort -V | tail -n1)/android.jar
echo "build-tools=$BT platform=$PLAT"

echo "== 1/7 download engine APK"
URL='https://nightly.link/AngelAuraMC/Amethyst-Android/workflows/android/v3_openjdk/app-debug%20%28recommended%29.zip'
if curl -fL --retry 3 -o engine.zip "$URL" && unzip -tq engine.zip >/dev/null 2>&1; then
  unzip -oq engine.zip -d dl
else
  echo "nightly.link failed, trying GitHub releases"
  gh release download --repo AngelAuraMC/Amethyst-Android --pattern '*.apk' --dir dl || true
fi
APK=$(find dl -name '*.apk' -printf '%s %p\n' | sort -n | tail -n1 | cut -d' ' -f2-)
[ -n "$APK" ] || { echo "No engine APK could be downloaded"; exit 1; }
ls -lh "$APK"

echo "== 2/7 tools"
gh release download v2.10.0 --repo iBotPeaches/Apktool --pattern 'apktool_*.jar' --output apktool.jar --clobber

echo "== 3/7 compile overlay"
mkdir cls dex
javac --release 8 -encoding UTF-8 -cp "$PLAT" -d cls $(find "$ROOT/overlay" -name '*.java')
"$BT/d8" --release --min-api 21 --lib "$PLAT" --output dex $(find cls -name '*.class')
ls dex

echo "== 4/7 decode engine"
java -Xmx4g -jar apktool.jar d -s -f -o dec "$APK"

echo "== 5/7 patch"
MAN=dec/AndroidManifest.xml
RES=dec/res
PKG=$(grep -o 'package="[^"]*"' "$MAN" | head -n1 | cut -d'"' -f2)
echo "package=$PKG"

for attr in icon roundIcon; do
  ref=$(grep -o "android:$attr=\"@[a-z]*/[A-Za-z0-9_]*\"" "$MAN" | head -n1 | sed 's/.*"@\(.*\)"/\1/' || true)
  [ -z "$ref" ] && continue
  type=${ref%%/*}; name=${ref##*/}
  find "$RES" -type f -name "$name.*" -delete
  dir="$RES/$type-xxxhdpi"; [ "$type" = "drawable" ] && dir="$RES/drawable-nodpi"
  mkdir -p "$dir"; cp "$ROOT/assets/icon.png" "$dir/$name.png"
  echo "icon -> $dir/$name.png"
done

mkdir -p dec/assets
if [ -f dec/assets/amethyst.png ]; then cp "$ROOT/assets/icon.png" dec/assets/amethyst.png; fi
cp "$ROOT/assets/glossy_bg.gif" dec/assets/glossy_bg.gif
cp "$ROOT/assets/icon.png" dec/assets/glossy_icon.png

find "$RES" -name strings.xml -path '*values*' -exec sed -i -E 's#(<string name="app_(short_)?name"[^>]*>)[^<]*(</string>)#\1Glossy Launcher\3#' {} +
find "$RES" -name '*.xml' -path '*values*' -exec perl -pi "$ROOT/brand.pl" {} +

sed -i "s#</application>#    <provider android:name=\"com.glossy.launcher.GlossyInit\" android:authorities=\"$PKG.glossyinit\" android:exported=\"false\" />\n</application>#" "$MAN"
grep -q GlossyInit "$MAN"

N=$(ls dec/classes*.dex | wc -l)
cp dex/classes.dex "dec/classes$((N+1)).dex"
echo "added classes$((N+1)).dex"

echo "== 6/7 rebuild + sign"
java -Xmx4g -jar apktool.jar b dec -o unsigned.apk
"$BT/zipalign" -f -p 4 unsigned.apk aligned.apk
keytool -genkeypair -keystore debug.jks -storepass android -keypass android -alias glossy \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Glossy Launcher"
"$BT/apksigner" sign --ks debug.jks --ks-pass pass:android --key-pass pass:android \
  --out "$ROOT/out/GlossyLauncher.apk" aligned.apk

echo "== 7/7 verify"
ls -lh "$ROOT/out/GlossyLauncher.apk"
echo "java runtime entries: $(unzip -l "$ROOT/out/GlossyLauncher.apk" | grep -c 'components/jre' || true)"
"$BT/apksigner" verify "$ROOT/out/GlossyLauncher.apk" && echo "signature OK"
