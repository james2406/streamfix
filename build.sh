#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
source env.sh
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
tools="$sdk/build-tools/36.0.0"
android="$sdk/platforms/android-36/android.jar"
keys="${STREAMFIX_KEYS:-$HOME/.android/streamfix}"
mkdir -p out
temp=$(mktemp -d "$PWD/out/build.XXXXXX")
trap 'rm -rf "$temp"' EXIT
mkdir "$temp/classes"
"$tools/aapt2" compile --dir res -o "$temp/res.zip"
"$tools/aapt2" link -I "$android" --manifest AndroidManifest.xml --java "$temp" \
    -o "$temp/base.apk" "$temp/res.zip"
javac --release 11 -Xlint:all -cp "$android" -d "$temp/classes" \
    "$temp/tv/streamfix/R.java" src/tv/streamfix/*.java
min_api=$("$tools/aapt2" dump badging "$temp/base.apk" | awk -F"'" '/^minSdkVersion:/ {print $2}')
"$tools/d8" --release --min-api "${min_api:?Missing manifest minSdkVersion}" \
    --lib "$android" --output "$temp" "$temp"/classes/tv/streamfix/*.class
(cd "$temp" && zip -q base.apk classes.dex)
"$tools/zipalign" -f 4 "$temp/base.apk" "$temp/aligned.apk"
if [[ ! -e "$keys/key.p12" ]]; then
  (
    umask 077
    mkdir -p "$keys"
    if [[ ! -e "$keys/pass" ]]; then openssl rand -hex 32 > "$keys/pass"; fi
    keytool -genkeypair -storetype PKCS12 -keystore "$keys/key.p12" -storepass:file "$keys/pass" \
        -alias streamfix -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=StreamFix Local"
  )
fi
"$tools/apksigner" sign --ks "$keys/key.p12" --ks-pass "file:$keys/pass" \
    --out out/StreamFix.apk "$temp/aligned.apk"
"$tools/apksigner" verify --verbose out/StreamFix.apk
ls -lh out/StreamFix.apk
