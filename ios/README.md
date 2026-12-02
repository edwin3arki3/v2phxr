# v2pher for iPhone

A SwiftUI app and a Packet Tunnel extension, written in Swift. The app follows Apple's Human Interface Guidelines:
system lists, sheets and bars, SF Pro and SF Symbols, Dynamic Type, light and dark with the system. Its one own
colour is the tint (the v2pher green). The extension runs Xray through
[libXray](https://github.com/XTLS/libXray); the phone's packets go straight into Xray's own TUN inbound, so there
is no tun2socks layer in between.

Nothing here is built on a Mac you own: GitHub Actions does it (`.github/workflows/ios.yml`).

| What you do | What happens |
|---|---|
| Push to `main` touching `ios/` | The app is compiled without signing, as a check |
| `./ios/release.sh` (or a tag `ios-v0.1.1`) | That version is built, signed and sent to TestFlight |

## Ship a TestFlight build

After the one-time Apple setup below, and once you are logged in to GitHub:

```
gh auth login          # once
./ios/release.sh       # next patch → TestFlight
```

One command does the rest: writes notes if missing, sets the version, commits, tags
`ios-vX.Y.Z`, pushes; CI archives, signs and uploads to TestFlight.

```
./ios/release.sh current   # ship MARKETING_VERSION as it is now
./ios/release.sh minor     # next minor
./ios/release.sh 0.2.0     # exact version
./ios/release.sh --dry-run
```

On the iPhone: install **TestFlight**, sign in with a team Apple ID, wait for Apple to process the
build (about 10–30 minutes), then install from TestFlight. Add yourself under the app's TestFlight
**Internal Testing** group in App Store Connect the first time.

## Layout

- `project.yml`: the Xcode project, made by [XcodeGen](https://github.com/yonaskolb/XcodeGen) in CI;
  `MARKETING_VERSION` is the App Store version a release tag must match
- `release.sh`: one-command ship to TestFlight (bump, tag, push)
- `App/`: the app: Home, Servers, Routing, Logs
- `Tunnel/`: the extension iOS runs while the VPN is on
- `Shared/`: what both use: the files they pass each other, the share-link reader, the fragment setting
- `release-notes/`: one file per version (`ios-vX.Y.Z.md`); required before a tag build

## One-time setup (Apple side)

These are done once, in a browser, by the owner of the Apple Developer account.

### 1. Identifiers: https://developer.apple.com/account/resources/identifiers/list

1. **App Group.** Click the blue **+**, choose **App Groups**, Continue. Description `v2pher`, Identifier
   `group.com.v2pher.app`. Continue, Register.
2. **The app.** Click **+**, choose **App IDs**, Continue, **App**, Continue. Description `v2pher`, Bundle ID
   **Explicit** `com.v2pher.app`. In the list of capabilities tick **App Groups**, **Network Extensions** and
   **Push Notifications**. Continue, Register.
3. **The extension.** The same again with Description `v2pher tunnel`, Bundle ID `com.v2pher.app.tunnel`, with
   **App Groups** and **Network Extensions** (no Push Notifications here).
4. Open each of the two App IDs again, click **Configure** next to App Groups, tick `group.com.v2pher.app`,
   Continue, Save.

If Apple says `com.v2pher.app` is taken, pick another (for example `com.yourname.v2pher`), use it everywhere above
(`group.<id>`, `<id>.tunnel`), and put it in the repository variable `IOS_BUNDLE_ID` (step 4).

### 2. The app record: https://appstoreconnect.apple.com/apps

Click **+**, **New App**. Platform **iOS**, Name `v2pher` (any free name), Primary language English, Bundle ID
`com.v2pher.app` from the list, SKU `v2pher-ios`, Full Access. Create.

### 3. The API key: https://appstoreconnect.apple.com/access/integrations/api

Under **Team Keys** click **+**. Name `v2pher CI`, Access **Admin** (Xcode's cloud signing needs it). Generate.
Then:

- **Download** the key file `AuthKey_XXXXXXXXXX.p8`. It can be downloaded only once.
- Note the **Key ID** in its row, and the **Issuer ID** above the list.
- The **Team ID** is at https://developer.apple.com/account under Membership details.

### 3b. The push key (for operator notifications): https://developer.apple.com/account/resources/authkeys/list

This is a different key from the one in step 3, and it never goes to GitHub: it goes on the panel, which sends
the notifications to Apple.

Click **+**. Name `v2pher push`, tick **Apple Push Notifications service (APNs)**, Continue, Register, then
**Download** the `AuthKey_XXXXXXXXXX.p8` (once only) and note its **Key ID**. The panel needs this file, the Key ID
and the Team ID.

### 4. GitHub secrets: Settings → Secrets and variables → Actions → New repository secret

| Name | Value |
|---|---|
| `ASC_KEY_ID` | the Key ID |
| `ASC_ISSUER_ID` | the Issuer ID |
| `ASC_KEY_P8` | the whole text of the `.p8` file (open it in Notepad, copy everything) |
| `APPLE_TEAM_ID` | the Team ID |

Only if the bundle id is not `com.v2pher.app`: on the **Variables** tab, `IOS_BUNDLE_ID` with your bundle id.

### 5. On the iPhone

Install **TestFlight** from the App Store and sign in with the same Apple ID. In App Store Connect, under the app's
**TestFlight** tab, add yourself to an **Internal Testing** group. After each tag build Apple takes 10 to 30
minutes to process it; the first time it also asks one question about encryption (see below).

## Things to know

- **Export compliance.** The app encrypts traffic, so App Store Connect asks about encryption for each build
  ("Missing Compliance" → Manage). That answer is a declaration by the account owner; this project does not make
  it for you in `Info.plist`.
- **A VPN extension does not run in the simulator.** Only a real iPhone shows whether traffic passes.
- **Memory.** iOS gives a tunnel extension about 50 MB. No geoip/geosite files are loaded for that reason; routing
  is written as plain address ranges.
- **Per-app exclusion** is not available to this kind of app on iOS.

## Licences of what is bundled

- libXray: MIT. Xray-core: MPL-2.0. Linked unmodified, as libXray's release builds them.
- No fonts are bundled: the app uses the system's.
