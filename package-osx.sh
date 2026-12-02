#!/bin/bash
# v2pher: packages the macOS app. Run on macOS, after `dotnet publish` of v2rayN.Desktop into <output folder>.
#
#   package-osx.sh <macos-64|macos-arm64> <output folder> <version>
#
# Adds what the app needs beside itself (the cores, the Aether core, the two DNS tunnel clients, the rule files), wraps
# the folder as v2pher.app, signs it ad hoc so that macOS will start it, and writes:
#
#   v2pher-<arch>.dmg   to install from: open it and drag v2pher to Applications
#   v2pher-<arch>.zip   the same app as a zip, the name the in-app updater downloads
#
# Every download that publishes a hash is checked against it; a failed check fails the packaging.
# Needs bash, wget, 7z, go, python3, openssl, sips, iconutil, codesign and create-dmg.
set -o errexit
set -o pipefail
set -o nounset

Arch="$1"
OutputPath="$2"
Version="$3"
ScriptDir="$(cd "$(dirname "$0")" && pwd)"

case "$Arch" in
  macos-64)
    XrayAsset="Xray-macos-64.zip"
    GoArch="amd64"
    MasterDnsAsset="MasterDnsVPN_Client_MacOS_AMD64.zip"
    MasterDnsSha256="47fb8eedb98f3c1caa4f427571243a42062b42ae690ea67c4a7104a69d19cfd7"
    ;;
  macos-arm64)
    XrayAsset="Xray-macos-arm64-v8a.zip"
    GoArch="arm64"
    MasterDnsAsset="MasterDnsVPN_Client_MacOS_ARM64.zip"
    MasterDnsSha256="1ac9c2ab9897c06beb4e13991c9318135b8cdafefe49e876bd6a48722a1cce88"
    ;;
  *)
    echo "Unknown architecture: $Arch (macos-64 or macos-arm64)" >&2
    exit 1
    ;;
esac

# The same versions of the DNS tunnel clients as the Windows download (.github/workflows/ci.yml)
MASTERDNS_TAG="v2026.11.18.210322-7198b45"
DNSTT_TAG="v1.20260501.0"
DNSTT_COMMIT="0c5c52a57d899c05428c116898941761a2ed83c2"

# The cores upstream ships for macOS: sing-box, mihomo and the others, with their support files
CoreZip="v2rayN-${Arch}.zip"
wget -nv -O "$CoreZip" "https://github.com/2dust/v2rayN-core-bin/raw/refs/heads/master/$CoreZip"
7z x -y "$CoreZip" > /dev/null
cp -rf "v2rayN-${Arch}/"* "$OutputPath"

# PattN: patterniha/Xray-core instead of the upstream core
wget -nv -O xray-core.zip "https://github.com/patterniha/Xray-core/releases/latest/download/$XrayAsset"
7z x -y -oxray-core xray-core.zip > /dev/null
mkdir -p "$OutputPath/bin/xray"
cp -f xray-core/xray "$OutputPath/bin/xray/xray"
chmod +x "$OutputPath/bin/xray/xray"

# PattN: the Aether core and Psiphon's server list (package-aether.sh checks both)
bash "$ScriptDir/package-aether.sh" "$Arch" "$OutputPath/bin"

# v2pher: the MasterDNS client, at a fixed version and checked against its hash
wget -nv -O masterdns.zip "https://github.com/masterking32/MasterDnsVPN/releases/download/$MASTERDNS_TAG/$MasterDnsAsset"
echo "$MasterDnsSha256  masterdns.zip" | shasum -a 256 -c -
7z x -y -omasterdns-x masterdns.zip > /dev/null
mkdir -p "$OutputPath/bin/masterdns"
find masterdns-x -type f ! -name 'README*' -exec cp -f {} "$OutputPath/bin/masterdns/" \;
wget -nv -O "$OutputPath/bin/masterdns/LICENSE.txt" "https://raw.githubusercontent.com/masterking32/MasterDnsVPN/$MASTERDNS_TAG/LICENSE"
{
  echo "MasterDnsVPN client $MASTERDNS_TAG, by MasterkinG32, under the MIT licence (LICENSE.txt)."
  echo "Source: https://github.com/masterking32/MasterDnsVPN"
} > "$OutputPath/bin/masterdns/NOTICE.txt"
# The client is the one file that is neither a settings file nor a text
for f in "$OutputPath/bin/masterdns/"*; do
  case "$f" in
    *.toml|*.txt|*.md|*.MD|*.html) chmod -x "$f" ;;
    *) chmod +x "$f" ;;
  esac
done
ls -la "$OutputPath/bin/masterdns"

# v2pher: dnstt-client, built from its source at a fixed tag and commit
git clone --quiet https://www.bamsoftware.com/git/dnstt.git dnstt-src
git -C dnstt-src checkout --quiet "$DNSTT_TAG"
test "$(git -C dnstt-src rev-parse HEAD)" = "$DNSTT_COMMIT"
(cd dnstt-src && GOOS=darwin GOARCH="$GoArch" CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o ../dnstt-client ./dnstt-client)
mkdir -p "$OutputPath/bin/dnstt"
cp dnstt-client "$OutputPath/bin/dnstt/dnstt-client"
chmod +x "$OutputPath/bin/dnstt/dnstt-client"
if [ -f dnstt-src/COPYING ]; then cp dnstt-src/COPYING "$OutputPath/bin/dnstt/COPYING.txt"; fi
{
  echo "dnstt-client $DNSTT_TAG (commit $DNSTT_COMMIT), by David Fifield, in the public domain (COPYING.txt)."
  echo "Built from source for this download. Source: https://www.bamsoftware.com/software/dnstt/"
} > "$OutputPath/bin/dnstt/NOTICE.txt"
ls -la "$OutputPath/bin/dnstt"

# The routing rule files
wget -nv -O "$OutputPath/bin/geosite.dat" "https://github.com/Chocolate4U/Iran-v2ray-rules/releases/latest/download/geosite.dat"
wget -nv -O "$OutputPath/bin/geoip.dat" "https://github.com/Chocolate4U/Iran-v2ray-rules/releases/latest/download/geoip.dat"
mkdir -p "$OutputPath/bin/srss"
wget -nv -O "$OutputPath/bin/srss/geosite-category-ir.srs" "https://raw.githubusercontent.com/chocolate4u/Iran-sing-box-rules/rule-set/geosite-category-ir.srs"
wget -nv -O "$OutputPath/bin/srss/geoip-ir.srs" "https://raw.githubusercontent.com/chocolate4u/Iran-sing-box-rules/rule-set/geoip-ir.srs"

# The app bundle
PackagePath="v2pher-Package-${Arch}"
App="$PackagePath/v2pher.app"
rm -rf "$PackagePath"
mkdir -p "$App/Contents/Resources"
cp -rf "$OutputPath" "$App/Contents/MacOS"
echo "When this file exists, app will not store configs under this folder" > "$App/Contents/MacOS/NotStoreConfigHere.txt"
chmod +x "$App/Contents/MacOS/v2pher"
if [ -f "$App/Contents/MacOS/AmazTool" ]; then chmod +x "$App/Contents/MacOS/AmazTool"; fi

# The icon: v2pher's own mark, in the sizes macOS asks for
Logo="$ScriptDir/v2rayN/v2rayN.Desktop/Assets/logo.png"
Iconset="AppIcon.iconset"
rm -rf "$Iconset"
mkdir -p "$Iconset"
for size in 16 32 128 256 512; do
  sips -z "$size" "$size" "$Logo" --out "$Iconset/icon_${size}x${size}.png" > /dev/null
  double=$((size * 2))
  sips -z "$double" "$double" "$Logo" --out "$Iconset/icon_${size}x${size}@2x.png" > /dev/null
done
iconutil -c icns "$Iconset" -o "$App/Contents/Resources/AppIcon.icns"

cat > "$App/Contents/Info.plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleDevelopmentRegion</key>
  <string>en</string>
  <key>CFBundleLocalizations</key>
  <array>
    <string>en</string>
    <string>fa</string>
    <string>zh-Hans</string>
    <string>zh-Hant</string>
    <string>fr</string>
    <string>ru</string>
    <string>hu</string>
  </array>
  <key>CFBundleDisplayName</key>
  <string>v2pher</string>
  <key>CFBundleExecutable</key>
  <string>v2pher</string>
  <key>CFBundleIconFile</key>
  <string>AppIcon</string>
  <key>CFBundleIconName</key>
  <string>AppIcon</string>
  <key>CFBundleIdentifier</key>
  <string>app.v2pher.desktop</string>
  <key>CFBundleName</key>
  <string>v2pher</string>
  <key>CFBundlePackageType</key>
  <string>APPL</string>
  <key>CFBundleShortVersionString</key>
  <string>${Version}</string>
  <key>CFBundleVersion</key>
  <string>${Version}</string>
  <key>CSResourcesFileMapped</key>
  <true/>
  <key>NSHighResolutionCapable</key>
  <true/>
  <key>LSMinimumSystemVersion</key>
  <string>13.6</string>
</dict>
</plist>
EOF

# Signed ad hoc: there is no Apple Developer certificate behind this build. macOS starts an ad hoc signed app after
# the user allows it once; an app with no signature at all it refuses on Apple silicon.
codesign --force --deep --sign - "$App"
codesign --verify --deep "$App"

# The zip the in-app updater downloads, and the disk image to install from
(cd "$PackagePath" && zip -qry "../v2pher-${Arch}.zip" "v2pher.app")
rm -f "v2pher-${Arch}.dmg"
create-dmg \
    --volname "v2pher" \
    --window-size 700 420 \
    --icon-size 100 \
    --icon "v2pher.app" 160 185 \
    --hide-extension "v2pher.app" \
    --app-drop-link 500 185 \
    "v2pher-${Arch}.dmg" \
    "$App"
ls -la "v2pher-${Arch}.dmg" "v2pher-${Arch}.zip"
