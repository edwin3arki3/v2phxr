The first version that looks like v2pher instead of PattNG.

- **One dark look** for the whole app: the desktop app's colours, Geist and Geist Mono.
- **Four places along the bottom:** Home, Servers, Routing and Logs. The side drawer is gone.
- **Home:** one big connect switch, the server in use, the address and country the connection comes out at, the time connected and the session's traffic. A yellow warning shows when the setup lets traffic go around the connection. The account button at the top leads to the settings and to signing out.
- **Servers are cards:** flag, name, protocol, delay, and the time and traffic that have gone through each. The one in use has a green edge.
- **Usage is reported**, as the sign-in screen says: while signed in and connected, every two minutes and when you disconnect, the time connected and the proxied traffic per server. Servers from the operator go by name; your own are counted together.
- The link to PattNG's Telegram channel is gone from the phone app.

**Not here yet**

- The globe on Home, proxy chains (hops) built on Home, Check a site, and SSH, DNSTT and MasterDNS servers. These exist in the desktop app and are next.
- Routing, Logs, Settings and the server editors are PattNG's screens in v2pher's colours, not redrawn yet.
- Android TV still has PattNG's layout.

**Which file:** `arm64-v8a` for nearly every phone; `universal` for the Android Studio emulator. Android 10 or newer. On an emulator with 16 KB memory pages Android shows an "App Compatibility" notice at start; tap OK, the app runs.

