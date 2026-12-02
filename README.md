# v2pher

A personal Windows VPN and proxy client. One app for V2Ray/Xray, sing-box and
related cores, with per-app exclusion and a clear account of why a connection
failed.

Status: early development. Releases are on the
[Releases page](https://github.com/edwin3arki3/v2phxr/releases): download
`v2pher-windows-64.zip`, unzip it and run `v2pher.exe`. Every push also builds
the same download in CI (the `v2pher-windows-64` artifact).

## What it does

### Added in v2pher

- **One window, five pages.** Home, Servers, Excluded apps, Routing and Logs
  are pages of the main window, in the top bar.
- **Home.** One switch; four checks on every connect (core, server, handshake,
  internet) that name the one that failed and why; the exit IP, its country and
  flag; connected time; download and upload speed and totals; an IP and IPv6
  leak check with a yellow alert.
- **Excluded apps.** Pick apps that go around the VPN and connect directly.
  Each app can be excluded in system proxy mode, in TUN mode, or in both. Works
  with the Xray and sing-box cores.
- **Servers.** Paste a link, scan a QR code or add by hand; "New proxy chain"
  and "New auto-select group" are buttons on the page.
- **Routing.** The rule sets with the one in use; switch, edit or remove on the
  row.
- **SSH.** A server type of its own, run by the sing-box core.
- **DNS tunnels: MasterDNS and DNSTT.** The client program of the tunnel runs
  beside the core and opens a local port; the profile is an ordinary server at
  that port, so a tunnel works alone, as a hop of a proxy chain, or in a group.
  Both clients are in the download (`bin/masterdns`, `bin/dnstt`), with their
  licences and where they came from.

### Inherited from the base

These come from the projects v2pher is built on and have not been re-tested
here yet.

- Protocols: VLESS, VMess, Trojan, Shadowsocks, SOCKS, HTTP, Hysteria2, TUIC,
  WireGuard, AnyTLS, NaiveProxy.
- Proxy chains and policy groups.
- Subscriptions, routing rules, DNS settings.
- System proxy mode and TUN mode.
- Delay and speed tests.
- The Aether core, TLS cipher suite selection and the unsafe fingerprint option
  (from PattN).

### Planned

- DNS leak check.

## Versions and releases

The version is in `v2rayN/Directory.Build.props`. Pushing the tag `v<version>`
builds the download and publishes it as a GitHub release, with the notes in
`docs/release-notes/v<version>.md`. CI refuses a tag that does not match the version
in the code.

## Build

Requires the .NET 10 SDK.

```
git clone --recurse-submodules <this repo>
cd v2rayN
dotnet publish ./v2rayN.Desktop/v2rayN.Desktop.csproj -c Release -r win-x64 -p:SelfContained=true -p:EnableWindowsTargeting=true -o ../out
```

Run the tests:

```
dotnet test --project ./v2rayN/ServiceLib.Tests -c Release
```

That build does not include the cores. The CI workflow adds Xray, sing-box,
Aether and the routing rule files and uploads the result as `v2pher-windows-64`.

## Where it comes from

v2pher is a fork of [PattN](https://github.com/patterniha/PattN) 8.0.2-P44,
which is a fork of [v2rayN](https://github.com/2dust/v2rayN) 8.0.2. Code
comments marked `PattN:` show what PattN changed; comments marked `v2pher:`
show what was changed here.

## Licence

GPL-3.0, the same as v2rayN and PattN. See [LICENSE](LICENSE) and the
third-party notices in [licenses](licenses).
