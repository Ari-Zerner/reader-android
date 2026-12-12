#!/bin/bash
# Sign the latest successful CI build (or RUN) and publish it for the app's self-update: Reader.apk and latest.json in
# /opt/reader-web/android, which server.py serves at https://reader.arizerner.com/android/ (exactly those two names).
# Installed apps pick it up next time they're opened and install it when Reader goes to the background.
# Also publishes it to the Keel app store with app-download.
# Refuses a versionCode (the CI run number) not above the live one. Usage: publish.sh [RUN_ID]
set -euo pipefail
cd "$(dirname "$0")"
R=${1:-$(gh run list -R Ari-Zerner/reader-android -L 1 --status success --json databaseId -q '.[0].databaseId')}
N=$(gh run view "$R" -R Ari-Zerner/reader-android --json number -q .number)
LIVE=$(curl -fsS https://reader.arizerner.com/android/latest.json 2>/dev/null | python3 -c "import sys,json;print(json.load(sys.stdin)['versionCode'])" 2>/dev/null || echo 0)
if [ "$N" -le "$LIVE" ]; then echo "refusing: versionCode $N is not higher than the live $LIVE" >&2; exit 1; fi
APK=$(./sign.sh "$R" | grep '\.apk$' | tail -1)
pkg=$(aapt dump badging "$APK" | sed -n "s/^package: name='\([^']*\)' versionCode='\([0-9]*\)'.*/\1 \2/p")
[ "$pkg" = "com.arizerner.reader $N" ] || { echo "refusing: the APK says '$pkg', expected 'com.arizerner.reader $N'" >&2; exit 1; }
D=/opt/reader-web/android; install -d -m 755 "$D"
install -m 644 "$APK" "$D/Reader.apk.new" && mv -f "$D/Reader.apk.new" "$D/Reader.apk"
printf '{"versionCode": %s, "versionName": "0.1.%s", "url": "https://reader.arizerner.com/android/Reader.apk"}\n' "$N" "$N" > "$D/latest.json.new"
chmod 644 "$D/latest.json.new" && mv -f "$D/latest.json.new" "$D/latest.json"
curl -fsS https://reader.arizerner.com/android/Reader.apk | cmp - "$APK"
# Also list it in the Keel app store (download.arizerner.com/reader/android/), which installs and updates it silently.
S=$(mktemp -d); trap 'rm -rf "$S"' EXIT; cp "$APK" "$S/Reader-0.1.$N.apk"
printf '{"versionCode": %s, "versionName": "0.1.%s", "url": "https://download.arizerner.com/reader/android/Reader-0.1.%s.apk"}\n' "$N" "$N" "$N" > "$S/latest.json"
app-download publish reader --apk "$S/Reader-0.1.$N.apk" --latest "$S/latest.json" --from reader
echo "$(date -u +%FT%TZ) published Android 0.1.$N (run $R)" | tee -a /var/log/reader-deploy.log
