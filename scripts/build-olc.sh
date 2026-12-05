#!/bin/sh
# Builds olcRTC's own program for each ABI into app/libs/olc/jni/<abi>/libolcrtc.so
# and the licenses of everything in it into app/libs/olc/licenses.txt. The app runs
# it as a separate process for olcrtc:// paths. It is named like a library so that
# Android installs it beside the app's code, the one place an app may run a program
# from. Needs Go, git and the NDK. Upstream olcRTC, pinned:
set -e
REV=92b2332769c3dd5000584366201572efc448065f
APP=$(cd "$(dirname "$0")/.." && pwd)
OUT="$APP/app/libs/olc"
SRC="$OUT/src"
NDK=${ANDROID_NDK_HOME:-"${ANDROID_HOME:-$HOME/Library/Android/sdk}/ndk/27.3.13750724"}
CLANG="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin"
ABIS="arm64-v8a:arm64:aarch64-linux-android armeabi-v7a:arm:armv7a-linux-androideabi x86_64:amd64:x86_64-linux-android"

built() {
  [ "$(cat "$OUT/rev" 2>/dev/null)" = "$REV" ] || return 1
  for t in $ABIS; do [ -f "$OUT/jni/${t%%:*}/libolcrtc.so" ] || return 1; done
}
if built; then echo "olc: up to date ($REV)"; exit 0; fi

if [ "$(git -C "$SRC" rev-parse HEAD 2>/dev/null)" != "$REV" ]; then
  rm -rf "$SRC"
  git init -q "$SRC"
  git -C "$SRC" fetch -q --depth 1 https://github.com/openlibrecommunity/olcrtc.git "$REV"
  git -C "$SRC" checkout -q FETCH_HEAD
fi
cd "$SRC"
rm -rf "$OUT/jni" "$OUT/rev"
# Linked by the NDK's clang (android/arm has no other way), 16 KB page aligned like the
# app's other native code. -checklinkname=0: pion's interface lister (wlynxg/anet)
# reaches into the standard library on Android.
for t in $ABIS; do
  abi=${t%%:*}; rest=${t#*:}
  mkdir -p "$OUT/jni/$abi"
  GOOS=android GOARCH=${rest%%:*} GOARM=7 CGO_ENABLED=1 CC="$CLANG/${rest#*:}26-clang" nice -n 10 go build -trimpath -buildmode=pie \
    -ldflags="-s -w -checklinkname=0 -extldflags=-Wl,-z,max-page-size=16384" -o "$OUT/jni/$abi/libolcrtc.so" ./cmd/olcrtc
done

emit() { # label dir
  for f in LICENSE LICENSE.md LICENSE.txt LICENCE COPYING; do
    if [ -f "$2/$f" ]; then
      printf '==== %s ====\n\n' "$1"; cat "$2/$f"; printf '\n'
      for n in NOTICE NOTICE.txt NOTICE.md; do [ -f "$2/$n" ] && { cat "$2/$n"; printf '\n'; }; done
      return 0
    fi
  done
  echo "olc: no license file for $1 in $2" >&2
  exit 1
}
{
  echo "olcRTC, which the app runs as a separate program for olcrtc:// paths, includes the following."
  echo
  GOOS=android GOARCH=arm64 CGO_ENABLED=1 go list -deps -f '{{with .Module}}{{.Dir}}|{{.Path}}{{end}}' ./cmd/olcrtc |
    sort -u | while IFS='|' read -r dir label; do [ -n "$dir" ] && emit "$label" "$dir"; done
} > "$OUT/licenses.txt"
echo "$REV" > "$OUT/rev"
for t in $ABIS; do echo "olc ${t%%:*}: $(wc -c < "$OUT/jni/${t%%:*}/libolcrtc.so") bytes"; done
echo "olc licenses: $(grep -c '^==== ' "$OUT/licenses.txt") modules"
