#!/bin/bash
set -o errexit
set -o pipefail
set -o nounset
__dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

# Builds the three programs behind the SSH, DNSTT and MasterDNS server types. None of them is part
# of a core: each is a program of its own that opens a port on the device, and the profile that uses
# it is an ordinary SOCKS server at that port to the Xray core.
#
#   libv2pherssh.so         v2pher's own SSH helper, from android/tunnel
#   libdnstt-client.so      dnstt-client, from its source at the tag and commit of deps.env
#   libmasterdns-client.so  the MasterDnsVPN client, from its source at the tag and commit of deps.env
#
# They are staged as lib<name>.so in libs-tunnel/<abi>/, so that the installer extracts them with
# execute permission beside the cores. The two sample files the MasterDnsVPN client is shipped with
# go to tunnel-assets/masterdns/, for the app's assets.
#
# Unlike the Psiphon client and lyrebird, which are static GOOS=linux programs, these are built for
# GOOS=android with cgo and the NDK's clang, for every ABI alike. Two reasons: a static linux
# program looks names up through /etc/resolv.conf, which Android does not have, while an android
# one asks the system's own resolver, and all three are given names (the SSH server, a DoH
# resolver); and only arm64 could be built for android without cgo. The link is the NDK's, with
# 16 KB pages asked for, which Android now expects of every native file.

if ! command -v go >/dev/null 2>&1; then
  echo "Go: go not found. install the Go toolchain"
  exit 1
fi
if ! command -v git >/dev/null 2>&1; then
  echo "git not found"
  exit 1
fi
if [[ -z "${NDK_HOME:-}" || ! -d "$NDK_HOME" ]]; then
  echo "Android NDK: NDK_HOME not found. please set env \$NDK_HOME"
  exit 1
fi

# The pins: DNSTT_TAG, DNSTT_COMMIT, MASTERDNS_TAG, MASTERDNS_COMMIT.
# shellcheck disable=SC1091
. "$__dir/deps.env"
: "${DNSTT_TAG:?DNSTT_TAG is not in deps.env}"
: "${DNSTT_COMMIT:?DNSTT_COMMIT is not in deps.env}"
: "${MASTERDNS_TAG:?MASTERDNS_TAG is not in deps.env}"
: "${MASTERDNS_COMMIT:?MASTERDNS_COMMIT is not in deps.env}"

# The same ABIs the Aether core and its helpers are built for; see compile-aether.sh.
ABIS="armeabi-v7a arm64-v8a x86_64"
# The app's minSdk; see compile-aether.sh and compile-hevtun.sh.
API_LEVEL=29

goarch_for () {
  case "$1" in
    armeabi-v7a) echo "arm" ;;
    arm64-v8a)   echo "arm64" ;;
    x86_64)      echo "amd64" ;;
    *) echo "unsupported abi: $1" >&2; exit 1 ;;
  esac
}

goarm_for () {
  case "$1" in
    armeabi-v7a) echo "7" ;;
    *)           echo "" ;;
  esac
}

clang_for () {
  case "$1" in
    armeabi-v7a) echo "armv7a-linux-androideabi$API_LEVEL" ;;
    arm64-v8a)   echo "aarch64-linux-android$API_LEVEL" ;;
    x86_64)      echo "x86_64-linux-android$API_LEVEL" ;;
    *) echo "unsupported abi: $1" >&2; exit 1 ;;
  esac
}

case "$(uname -s)" in
  Darwin) HOST_TAG_CANDIDATES="darwin-arm64 darwin-x86_64" ;;
  *)      HOST_TAG_CANDIDATES="linux-x86_64 linux-arm64" ;;
esac

TOOLCHAIN=""
for candidate in $HOST_TAG_CANDIDATES; do
  if [[ -d "$NDK_HOME/toolchains/llvm/prebuilt/$candidate/bin" ]]; then
    TOOLCHAIN="$NDK_HOME/toolchains/llvm/prebuilt/$candidate/bin"
    break
  fi
done
if [[ -z "$TOOLCHAIN" ]]; then
  echo "no llvm toolchain under $NDK_HOME/toolchains/llvm/prebuilt"
  exit 1
fi

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

# The helper is built from a copy, so that nothing Go writes (go.sum) changes the checkout.
cp -r "$__dir/tunnel" "$WORK/ssh"

# dnstt, as the desktop app's workflow (.github/workflows/ci.yml) takes it: the tag, which has to be
# the commit recorded.
echo "[tunnel] fetching dnstt $DNSTT_TAG"
git clone --quiet https://www.bamsoftware.com/git/dnstt.git "$WORK/dnstt"
git -C "$WORK/dnstt" -c advice.detachedHead=false checkout --quiet "$DNSTT_TAG"
found="$(git -C "$WORK/dnstt" rev-parse HEAD)"
if [[ "$found" != "$DNSTT_COMMIT" ]]; then
  echo "dnstt $DNSTT_TAG is commit $found, not the $DNSTT_COMMIT recorded in deps.env"
  exit 1
fi

# MasterDnsVPN: the tag whose Windows client the desktop app ships, which has to be the commit recorded.
echo "[tunnel] fetching MasterDnsVPN $MASTERDNS_TAG"
git init --quiet "$WORK/masterdns"
git -C "$WORK/masterdns" remote add origin https://github.com/masterking32/MasterDnsVPN.git
git -C "$WORK/masterdns" fetch --quiet --depth 1 origin "refs/tags/$MASTERDNS_TAG"
git -C "$WORK/masterdns" -c advice.detachedHead=false checkout --quiet FETCH_HEAD
found="$(git -C "$WORK/masterdns" rev-parse HEAD)"
if [[ "$found" != "$MASTERDNS_COMMIT" ]]; then
  echo "MasterDnsVPN $MASTERDNS_TAG is commit $found, not the $MASTERDNS_COMMIT recorded in deps.env"
  exit 1
fi

# The link is the NDK's (external), for every ABI: a position-independent program that uses Android's
# own C library, with LOAD segments aligned to 16 KB.
EXTLDFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"

# build <abi> <source folder> <package> <output> <how modules are read> [more -ldflags]
build () {
  local abi="$1" source="$2" package="$3" output="$4" mod="$5" more="${6:-}"
  local clang
  clang="$(clang_for "$abi")"
  if [[ ! -x "$TOOLCHAIN/$clang-clang" ]]; then
    echo "NDK clang not found: $TOOLCHAIN/$clang-clang"
    exit 1
  fi
  (
    cd "$source"
    CGO_ENABLED=1 \
    GOOS=android \
    GOARCH="$(goarch_for "$abi")" \
    GOARM="$(goarm_for "$abi")" \
    CC="$TOOLCHAIN/$clang-clang" \
    CXX="$TOOLCHAIN/$clang-clang++" \
    go build "-mod=$mod" -trimpath -buildvcs=false \
      -ldflags "-s -w -buildid= $more -linkmode=external -extldflags '$EXTLDFLAGS'" \
      -o "$output" "$package"
  )
}

# A 64-bit program whose LOAD segments are not aligned to 16 KB is refused here, not found out on a
# device. (The 32-bit ABI has 4 KB pages everywhere.)
check_alignment () {
  local abi="$1" file="$2" align
  case "$abi" in
    arm64-v8a|x86_64) ;;
    *) return 0 ;;
  esac
  if [[ ! -x "$TOOLCHAIN/llvm-readelf" ]]; then
    echo "llvm-readelf not found in $TOOLCHAIN"
    exit 1
  fi
  for align in $("$TOOLCHAIN/llvm-readelf" -lW "$file" | awk '$1 == "LOAD" { print $NF }'); do
    if (( align % 16384 != 0 )); then
      echo "$file: a LOAD segment is aligned to $align, not to 16 KB"
      exit 1
    fi
  done
}

OUT_DIR="$__dir/libs-tunnel"
rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR"

for abi in $ABIS; do
  mkdir -p "$OUT_DIR/$abi"

  echo "[tunnel] building the SSH helper for $abi"
  # -mod=mod: a checksum the committed go.sum lacks is fetched and checked against Go's checksum
  # database, where the default would stop the build.
  build "$abi" "$WORK/ssh" . "$OUT_DIR/$abi/libv2pherssh.so" mod

  echo "[tunnel] building dnstt-client for $abi"
  build "$abi" "$WORK/dnstt" ./dnstt-client "$OUT_DIR/$abi/libdnstt-client.so" readonly

  echo "[tunnel] building the MasterDnsVPN client for $abi"
  build "$abi" "$WORK/masterdns" ./cmd/client "$OUT_DIR/$abi/libmasterdns-client.so" readonly \
    "-X masterdnsvpn-go/internal/version.BuildVersion=$MASTERDNS_TAG"

  for lib in libv2pherssh.so libdnstt-client.so libmasterdns-client.so; do
    if [[ ! -s "$OUT_DIR/$abi/$lib" ]]; then
      echo "$lib missing for $abi"
      exit 1
    fi
    check_alignment "$abi" "$OUT_DIR/$abi/$lib"
  done
done

# The MasterDnsVPN client reads a settings file with some hundred settings and a list of resolvers.
# Its own release ships a sample of each beside the program, and so does the app, as assets: the
# settings are the base the app puts a profile's own lines over, and the list is used by a profile
# that names no resolvers. They are the samples of the same commit, under the names its release
# gives them.
ASSETS_DIR="$__dir/tunnel-assets"
rm -rf "$ASSETS_DIR"
mkdir -p "$ASSETS_DIR/masterdns"
cp "$WORK/masterdns/client_config.toml.simple" "$ASSETS_DIR/masterdns/client_config.toml"
cp "$WORK/masterdns/client_resolvers.simple" "$ASSETS_DIR/masterdns/client_resolvers.txt"

echo "[tunnel] staged:"
for abi in $ABIS; do
  ls -la "$OUT_DIR/$abi"
done
ls -la "$ASSETS_DIR/masterdns"
