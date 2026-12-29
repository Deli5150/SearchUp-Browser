#!/bin/zsh
# Makes the two packages the stores take, in build/extensions. Both are the files in extension/; Firefox's has its own manifest.
# Raise "version" in both manifests before sending a new one.
set -e
cd "${0:A:h}"
out=$PWD/build/extensions; rm -rf $out; mkdir -p $out/chrome $out/firefox
for b in chrome firefox; do cp -R extension/ $out/$b; cp licenses/Inter-OFL.txt $out/$b/inter-license.txt 2>/dev/null || true; done
cp extension-firefox/manifest.json $out/firefox/manifest.json
[[ $(grep '"version"' $out/chrome/manifest.json) == $(grep '"version"' $out/firefox/manifest.json) ]] || { echo "The two manifests have different versions."; exit 1; }
for b in chrome firefox; do (cd $out/$b && zip -qrX ../SearchUP-$b.zip . -x '.*' '*/.*'); done
ls -l $out/*.zip
