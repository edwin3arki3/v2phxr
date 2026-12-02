The Android app redrawn after the Windows and Mac app, screen by screen.

- **Home** as on the desktop: the status line, "Your connection is Unprotected" and "Connected to" the country with its flag, the wide connect switch, the four checks (Core, Server, Handshake, Internet), Change server and Add a hop, and the strip of numbers: public IP, exit location, connected for, downloaded, uploaded, delay, leak check.
- **The globe** on Home, with the same dotted land as the desktop: where you are, where the connection comes out, and the route between them through each hop.
- **Hops.** Add a hop on Home to build a chain server by server; the last one is where your traffic comes out. Tap a hop to move or remove it.
- **Servers** as cards with the desktop's wording: country, name, what the server is, the last test in a sentence, data used and time connected, with Use this server, Test and Edit.
- **Check a site**, on the Servers page: type an address and every server is tried with it, fastest first, each card saying whether it opens the site.
- **Excluded apps** as its own place: choose the apps that go around the VPN, with their icons and a search. A change is saved at once and applies the next time the VPN connects.
- **Routing and Logs** drawn the same way, and the sign-in screen as on the desktop.
- Five places along the bottom: Home, Servers, Excluded, Routing, Logs.
- "Check for update" finds new versions on the shared download page.

**Different from the desktop, on purpose or for now**

- Check a site counts a server as opening a site only when the site answers normally (HTTP 200 or 204). A site that answers with an error or a block page counts as not opening, where the desktop counts any answer.
- The four checks are coarser than on the desktop, and the leak check only tells whether your settings let traffic go around the VPN; it does not test for a leak.
- The globe cannot be turned or zoomed, and where "you" are is taken from the mobile network or the SIM.
- A chain built on Home is kept as one entry named "Home hops", which also appears among the servers. Saving chains as presets is not here.
- SSH, DNSTT and MasterDNS servers are not here yet.
- Settings, the server editors and the dialogs are still PattNG's screens in v2pher's colours. Android TV still has PattNG's layout.

**Which file:** `arm64-v8a` for nearly every phone; `universal` for the Android Studio emulator. Android 10 or newer.
