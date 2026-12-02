# v2pher for iPhone 0.1.0

The first build.

**Account**
- v2pher works only signed in, with an account the operator created or approved. The first screen is Sign In;
  Request Access sends a username and password for the operator to approve
- While you are signed in, your usage is reported to the operator: connected time, traffic, and the servers used
- When the operator requires a newer version, the app shows only an update screen

**Connecting**
- One large button on Home turns the VPN on and off
- Add a server by pasting its link (`vless://`, `trojan://`) or scanning its QR code
- Home shows the public IP and country traffic leaves from, how long the VPN has been on, and the session's upload
  and download
- A yellow warning when the VPN is on but websites still see your own address

**Servers**
- The servers of your account arrive by themselves after sign-in and cannot be edited or removed; signing out
  removes them. It sets how often it is asked, its name, and TLS fragmenting, for all servers or for one
- Subscriptions: paste a subscription's address and its servers are fetched at once, then again every 2 hours
  (or as often as the subscription says)
- Each server with its flag, name and the time it takes to reach (measured with the VPN off)

**Design**
- Built on Apple's own design: system lists, sheets and tab bar, SF Symbols, your text size, light and dark with the system

**Also**
- Logs of the last connection, from the tunnel and from the core
- Routing shows the fixed rules of this build: everything through the server, the local network direct

**Not yet**
- Routing rule sets, proxy chains, "Check a site"
- Subscriptions update while the app is open or when it is opened; iOS does not run it in between

Leaving single apps out of the VPN is not possible on iOS for an app like this, and will not come.

Core: Xray 26.11.9 through libXray.
