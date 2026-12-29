#!/bin/zsh
# Publishes the version set in app/build.gradle.kts, so that phones with the app are offered it.
# Usage: ./release.sh [--beta] "What's new"
#   --beta   only for phones that have Beta Updates turned on; name the version like 0.12-beta1
set -e
cd "${0:A:h}"
repo=Deli5150/SearchUp-Browser
beta=0; if [[ $1 == --beta ]]; then beta=1; shift; fi
notes=${1:?Say what is new, for example: ./release.sh "Smoother scrolling"}
code=$(sed -n 's/.*versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts)
name=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
if [[ $beta == 1 && $name != *-beta* ]]; then echo "$name isn't a beta name. Use something like $name-beta1."; exit 1; fi
if [[ $beta == 0 && $name == *-beta* ]]; then echo "$name is a beta. Add --beta, or give it its full name."; exit 1; fi

# Both feeds count: a phone never takes a version with a lower or equal code.
last=$({ curl -sfL https://github.com/$repo/releases/latest/download/update.json; gh api repos/$repo/contents/beta.json -H 'Accept: application/vnd.github.raw' 2>/dev/null || true; } | grep -o '"code": *[0-9]*' | grep -o '[0-9]*' | sort -n | tail -1)
if (( code <= ${last:-0} )); then echo "versionCode $code was used already. Raise it to $((last + 1))."; exit 1; fi

./gradlew -q :app:testDebugUnitTest :app:assembleRelease
out=$(mktemp -d); trap 'rm -rf $out' EXIT
for abi in arm64-v8a armeabi-v7a x86_64; do cp app/build/outputs/apk/release/app-$abi-release.apk $out/SearchUP-$abi.apk; done

python3 - $out $repo $code $name "$notes" $beta <<'P'
import hashlib, json, os, sys
out, repo, code, name, notes, beta = sys.argv[1:]
files = {}
for f in sorted(os.listdir(out)):
    data = open(f'{out}/{f}', 'rb').read()
    files[f[len('SearchUP-'):-4]] = dict(url=f'https://github.com/{repo}/releases/download/v{name}/{f}', size=len(data), sha256=hashlib.sha256(data).hexdigest())
json.dump(dict(code=int(code), name=name, minSdk=31, beta=beta == '1', notes=notes, files=files), open(f'{out}/update.json', 'w'), indent=1)
P
# Puts a file in the repository itself, under GitHub's no-reply address.
put() {
    local old=$(gh api repos/$repo/contents/$1 -q .sha 2>/dev/null || true)
    [[ $old == *[^0-9a-f]* ]] && old=
    python3 -c '
import base64, json, sys
file, note, old = sys.argv[1:]
who = dict(name="Deli5150", email="101855792+Deli5150@users.noreply.github.com")
print(json.dumps(dict(message=note, content=base64.b64encode(open(file, "rb").read()).decode(), author=who, committer=who, **(dict(sha=old) if old else {}))))' $2 "$3" "$old" | gh api -X PUT repos/$repo/contents/$1 --input - --silent
}

# Everything is uploaded before a phone can hear of it, so none sees half a release.
if [[ $beta == 0 ]]; then
    gh release create "v$name" $out/*.apk $out/update.json -R $repo --title "SearchUP $name" --notes "$notes" --latest
    # The front page links to the newest file by name.
    put README.md assets/releases-readme.md "Front page for $name"
else
    gh release create "v$name" $out/*.apk -R $repo --title "SearchUP $name" --notes "$notes" --prerelease
    put beta.json $out/update.json "Beta $name"
fi
echo "Version $name is out."
