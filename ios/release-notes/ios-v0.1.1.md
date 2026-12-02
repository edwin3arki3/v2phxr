# v2pher for iPhone 0.1.1

- Notifications: when the VPN goes down without you turning it off (the network was lost, another VPN took over,
  the connection failed), or cannot come up, the iPhone tells you. They are made on the phone itself; nothing is
  sent to or from a server for them. iOS asks for permission the first time the VPN connects
- Routing rules: the Routing page is now a list of rules, tried from the top. Each rule sends what it matches
  around the VPN (Direct), refuses it (Block) or keeps it on the server. Four come with the app and can be
  switched on and off and reordered: Bypass LAN (on), Apple Services, Ads and Trackers, Sites in Iran. Your own
  rules are added with "+": a name, an action, and a list of sites, addresses or ranges. Home shows how many
  direct rules are on. Changes apply the next time the VPN connects
- The ready-made lists are short on purpose: iOS gives a VPN about 50 MB of memory, which has no room for the
  large site lists other clients load. Sites in Iran covers names ending in .ir only; Ads and Trackers is a
  short list of well-known networks, not a full ad blocker
- IPv6 can be switched off on the Routing page; it is then refused inside the VPN, never sent around it
- Excluding apps, as on desktop and Android, is not possible on iPhone: iOS allows it only on devices managed by
  an organisation. Direct rules for sites and addresses are what iOS allows instead; the Routing page says so
- There is one server at a time, so there is no balancer or default-proxy choice
