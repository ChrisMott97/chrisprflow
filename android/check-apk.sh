#!/usr/bin/env bash
# Checks that Chris's phone can install this APK over the app it has: the signature, the version and the libraries.
# Usage: ./check-apk.sh <apk> <expected version code>
set -euo pipefail
apk=$1 code=$2
# SHA-256 of the certificate that signed the app on the phone. It is public: every APK holds it.
want=d04460c5e03e913635046a07f0048fb5fdffc561d4cd327563f34db78823572b
tools=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)

got=$("$tools/apksigner" verify --print-certs "$apk" | sed -n 's/^.*certificate SHA-256 digest: //p' | sort -u)
[ "$got" = "$want" ] || { echo "Signed with another key, so the phone would refuse it. Expected $want, got: $got" >&2; exit 1; }

info=$("$tools/aapt2" dump badging "$apk")
grep -q "^package: name='app.dictation' versionCode='$code' " <<< "$info" || { echo "Wrong app id or version code:" >&2; head -1 <<< "$info" >&2; exit 1; }
if grep -q "^application-debuggable" <<< "$info"; then echo "This is a debug build." >&2; exit 1; fi
grep -qx "native-code: 'arm64-v8a'" <<< "$info" || { echo "Expected only arm64-v8a libraries:" >&2; grep native-code <<< "$info" >&2; exit 1; }
echo "OK: version code $code, right key, arm64 only, $(($(wc -c < "$apk") / 1000000)) MB"
