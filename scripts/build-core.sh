#!/bin/sh
# Builds farvater-core's Android bindings into app/libs (and olcRTC's program,
# scripts/build-olc.sh) and regenerates the open-source licenses page
# (app/src/main/assets/licenses.txt).
# Needs Go, upstream gomobile (golang.org/x/mobile, not a fork), the NDK and a JDK.
set -e
APP=$(cd "$(dirname "$0")/.." && pwd)
CORE=${FARVATER_CORE:-"$(cd "$(dirname "$0")/../.." && pwd)/farvater-core"}
GOMOBILE=${GOMOBILE:-"$(go env GOPATH)/bin/gomobile"}
AAR=${FARVATER_AAR:-"$APP/app/libs/farvater-core.aar"}
export ANDROID_HOME=${ANDROID_HOME:-"$HOME/Library/Android/sdk"}
export ANDROID_NDK_HOME=${ANDROID_NDK_HOME:-"$ANDROID_HOME/ndk/27.3.13750724"}
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}
export PATH="$JAVA_HOME/bin:$(dirname "$GOMOBILE"):$PATH"
# gomobile runs `go mod tidy`, which also loads tests of dependencies; those
# import packages that farvater-core's clean-room shim leaves out on purpose.
export GOFLAGS=-e

"$APP/scripts/build-olc.sh"

# gomobile writes a go.mod that replaces the module with the absolute path of its
# directory, and -trimpath leaves that path in the library. Build from a copy at a
# path that names nobody.
NEUTRAL=/private/tmp/fvbuild/core
mkdir -p "$NEUTRAL"
rsync -a --delete --exclude .git "$CORE/" "$NEUTRAL/"
cd "$NEUTRAL"
# gomobile runs the go on PATH and ignores go.mod's toolchain line; put that
# toolchain first so the bindings get its standard library (security fixes).
export PATH="$(go env GOROOT)/bin:$PATH"
echo "core: building with $(go version | awk '{print $3}')"
# -checklinkname=0: github.com/wlynxg/anet (pion TURN, the vkturn:// path)
# reaches into net with go:linkname on Android; Go 1.23+ refuses that by default.
nice -n 10 "$GOMOBILE" bind -target=android/arm64,android/arm,android/amd64 -androidapi 26 \
  -javapkg app.farvater.core -trimpath \
  -ldflags="-s -w -checklinkname=0 -extldflags=-Wl,-z,max-page-size=16384" \
  -o "$AAR" ./mobile
rm -f "${AAR%.aar}-sources.jar"
CHECK=$(mktemp -d); unzip -q -o "$AAR" 'jni/*' -d "$CHECK"
if grep -a -l /Users/ -r "$CHECK"; then echo "core: build-machine paths in the library above" >&2; rm -rf "$CHECK"; exit 1; fi
rm -rf "$CHECK"

HEV="$APP/app/src/main/jni/hev-socks5-tunnel"
{
  echo "Farvater for Android includes the following open-source software."
  echo
  ./tools/licenses.sh
  printf '==== hev-socks5-tunnel ====\n\n'; cat "$HEV/LICENSE"; echo
  printf '==== hev-socks5-core ====\n\n'; cat "$HEV/src/core/LICENSE"; echo
  printf '==== hev-task-system ====\n\n'; cat "$HEV/third-part/hev-task-system/LICENSE"; echo
  printf '==== lwIP ====\n\n'; cat "$HEV/third-part/lwip/LICENSE"; echo
  printf '==== yaml (a branch of libyaml) ====\n\n'; cat "$HEV/third-part/yaml/License"; echo
  printf '==== libyaml ====\n\n'; cat "$APP/licenses/libyaml.txt"; echo
  cat "$APP/app/libs/olc/licenses.txt"; echo
  printf '==== ZXing (com.google.zxing:core) ====\n\n'
  echo "Copyright ZXing authors. Apache License 2.0; the full text appears above (github.com/tsyrenov1987/farvater-core)."
  echo
  printf '==== AndroidX, Jetpack Compose, Kotlin, kotlinx.coroutines, Material Symbols ====\n\n'
  echo "Apache License 2.0; the full text appears above (github.com/tsyrenov1987/farvater-core)."
  echo
  printf '==== Geologica (font) ====\n\n'; cat "$APP/licenses/OFL-Geologica.txt"; echo
  printf '==== Martian Mono (font) ====\n\n'; cat "$APP/licenses/OFL-MartianMono.txt"; echo
} > "$APP/app/src/main/assets/licenses.txt"
echo "core: $(ls -la "$AAR" | awk '{print $5}') bytes; licenses: $(wc -c < "$APP/app/src/main/assets/licenses.txt") bytes"
