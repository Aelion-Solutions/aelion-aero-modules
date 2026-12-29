#!/usr/bin/env bash
# Collects everything a release publishes in dist/release. CI runs it too, so a missing file shows up before the merge.
# Aelion Cloud finds the files by name in the latest release: keep the JAR prefixes and signs-compat.yml as they are.
set -euo pipefail

VERSION="${1:?usage: stage_release.sh <X.Y.Z>}"
OUT="dist/release"

rm -rf "$OUT"
mkdir -p "$OUT"

cp compat/signs-compat.yml "$OUT/"
cp "modules/luckperms/build/libs/aelion-luckperms-${VERSION}.jar" "$OUT/"
cp "modules/party/build/libs/aelion-party-${VERSION}.jar" "$OUT/"
cp "modules/proxy/build/libs/aelion-proxy-${VERSION}.jar" "$OUT/"
for band in bukkit-1_8 bukkit-1_13 paper-1_17 paper-1_21 paper-26; do
  cp "modules/signs/${band}/build/libs/aelion-signs-${band}-${VERSION}.jar" "$OUT/"
done

cd "$OUT"
sha256sum aelion-*.jar signs-compat.yml | sort -k2 > SHA256SUMS.txt
cat SHA256SUMS.txt
