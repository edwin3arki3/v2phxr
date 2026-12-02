The first v2pher for Android.

**You need an account.** The app opens on a sign-in screen and is only usable signed in, with an account the operator made or approved. You can ask for one from that screen. Signed in, the app receives the servers meant for you and keeps them up to date by itself; signed out, or blocked, it disconnects and those servers are removed.

- VLESS, VMess, Trojan, Shadowsocks, Hysteria2, WireGuard and the Aether core, as in PattNG 2.4.3, which this version is built on.
- Your own servers too: import one from a link, a QR code or the clipboard, or add a subscription. A subscription added from its link updates by itself every two hours.
- The operator can set TLS fragmenting for every server, or give one server its own.
- If the operator stops supporting a version, the app shows an update screen with the download.

**Not here yet**

- The app does not report usage yet. The sign-in screen says it does, because the next version will: time connected, traffic, and which servers were used.
- The screens are still PattNG's. The v2pher look (Home, Servers, Routing, Logs) comes next, then proxy chains on Home, Check a site, and SSH and DNS-tunnel servers.
- On Android TV the sign-in screen is not shown; connecting there is refused until you are signed in.

**Which file:** `arm64-v8a` for nearly every phone; `universal` if that one does not install. Android 10 or newer. If you installed a test build from the Actions page, uninstall it first: it was signed with a different key.

v2pher for Android is a fork of [PattNG](https://github.com/patterniha/PattNG) by @patterniha, itself a fork of [v2rayNG](https://github.com/2dust/v2rayNG) by 2dust, under GPL-3.0.
