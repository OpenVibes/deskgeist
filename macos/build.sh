#!/bin/sh
# Builds dist/Deskgeist.app (Apple silicon and Intel, ad-hoc signed) and a DMG. Needs Xcode's Swift toolchain.
# The icons come from ../brand/make-brand.py. Build a public copy from a folder outside your home: binaries remember their path.
set -e
cd "$(dirname "$0")"
VERSION=0.1.0
BUILD=1
APP="dist/Deskgeist.app"
DMG="dist/Deskgeist-$VERSION.dmg"

swift build -c release --arch arm64 --arch x86_64
BIN=$(swift build -c release --arch arm64 --arch x86_64 --show-bin-path)

rm -rf dist
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources/Fonts"
cp "$BIN/Deskgeist" "$APP/Contents/MacOS/"
cp ../brand/fonts/*.ttf "$APP/Contents/Resources/Fonts/"
cp MenuBar.png "$APP/Contents/Resources/"
sips -s format png -z 256 256 ../brand/icon-1024.png --out "$APP/Contents/Resources/Mark.png" >/dev/null
SET=$(mktemp -d)/AppIcon.iconset
mkdir -p "$SET"
for s in 16 32 128 256 512; do
  sips -z $s $s Icon-1024.png --out "$SET/icon_${s}x${s}.png" >/dev/null
  sips -z $((s * 2)) $((s * 2)) Icon-1024.png --out "$SET/icon_${s}x${s}@2x.png" >/dev/null
done
iconutil -c icns "$SET" -o "$APP/Contents/Resources/AppIcon.icns"

cat > "$APP/Contents/Info.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleName</key><string>Deskgeist</string>
  <key>CFBundleDisplayName</key><string>Deskgeist</string>
  <key>CFBundleIdentifier</key><string>com.openvibes.deskgeist</string>
  <key>CFBundleExecutable</key><string>Deskgeist</string>
  <key>CFBundleIconFile</key><string>AppIcon</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>$VERSION</string>
  <key>CFBundleVersion</key><string>$BUILD</string>
  <key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
  <key>LSMinimumSystemVersion</key><string>14.0</string>
  <key>LSApplicationCategoryType</key><string>public.app-category.productivity</string>
  <key>ATSApplicationFontsPath</key><string>Fonts</string>
  <key>NSPrincipalClass</key><string>NSApplication</string>
  <key>NSHighResolutionCapable</key><true/>
  <key>NSHumanReadableCopyright</key><string>Copyright 2026 OpenVibes</string>
  <!-- The server is usually plain HTTP on a private network. Only this key: adding NSAllowsLocalNetworking makes
       macOS ignore it, and then a server at an IP address can't load. -->
  <key>NSAppTransportSecurity</key><dict><key>NSAllowsArbitraryLoads</key><true/></dict>
  <key>NSLocalNetworkUsageDescription</key><string>Deskgeist connects to your own server.</string>
</dict>
</plist>
PLIST
codesign --force --sign - "$APP"
codesign --verify --verbose=1 "$APP"

STAGE=$(mktemp -d)
cp -R "$APP" "$STAGE/"
ln -s /Applications "$STAGE/Applications"
hdiutil create -volname "Deskgeist" -srcfolder "$STAGE" -ov -format UDZO "$DMG" >/dev/null
rm -rf "$STAGE"
ls -lh dist
