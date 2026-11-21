#!/bin/bash
# Fetch the latest (or given) unsigned CI build of reader-android, align and sign the APK on the box with the Reader key
# (which never leaves /root/.config/reader-android), verify, and print the signed APK's path. Usage: sign.sh [RUN_ID]
set -euo pipefail
R=${1:-$(gh run list -R Ari-Zerner/reader-android -L 1 --status success --json databaseId -q '.[0].databaseId')}
OUT=/root/.cache/reader-android/$R; rm -rf "$OUT"; mkdir -p -m 700 "$OUT"
gh run download "$R" -R Ari-Zerner/reader-android -n reader-unsigned -D "$OUT/in" >/dev/null
zipalign -f -p 4 "$(find "$OUT/in" -name '*.apk' | head -1)" "$OUT/aligned.apk"
set -a; . /root/.config/reader-android/keystore.env; set +a
apksigner sign --ks /root/.config/reader-android/reader.keystore --ks-key-alias reader --ks-pass env:KEYSTORE_PASS \
  --key-pass env:KEYSTORE_PASS --out "$OUT/Reader-$R.apk" "$OUT/aligned.apk"
unset KEYSTORE_PASS
apksigner verify "$OUT/Reader-$R.apk"
echo "$OUT/Reader-$R.apk"
