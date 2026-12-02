# The tunnel programs of v2pher for Android

Three server types of v2pher run through a program of their own, not through a core: **SSH**, **DNSTT**
and **MasterDNS**. Each program opens a port on the device (127.0.0.1), and the profile that uses it is an
ordinary SOCKS server at that port to the Xray core. So the core needs to know nothing about them, and such
a profile works alone, in a chain or in a group, as on the desktop app (`TunnelHelperManager.cs`).

The programs are shipped inside the APK as `lib<name>.so` in the native library folder, which is the only
place Android lets an app run a program from:

| File | What it is | Built from |
| --- | --- | --- |
| `libv2pherssh.so` | v2pher's own SSH helper | this folder |
| `libdnstt-client.so` | `dnstt-client`, unchanged | https://www.bamsoftware.com/git/dnstt.git at `DNSTT_TAG` / `DNSTT_COMMIT` of `../deps.env` |
| `libmasterdns-client.so` | the MasterDnsVPN client, unchanged | https://github.com/masterking32/MasterDnsVPN at `MASTERDNS_TAG` / `MASTERDNS_COMMIT` of `../deps.env` |

`../compile-tunnel.sh` builds all three for arm64-v8a, armeabi-v7a and x86_64 into `../libs-tunnel/<abi>/`,
and copies the sample settings and resolver list of MasterDnsVPN to `../tunnel-assets/masterdns/` for the
app's assets. The workflow (`.github/workflows/android.yml`) runs it, and runs this folder's tests first.

## The SSH helper

The desktop app speaks SSH through the sing-box core. Android has no sing-box, so this small program does
it: it connects to an SSH server and offers a SOCKS5 proxy on the device, as `ssh -D` does.

```
libv2pherssh.so --listen 127.0.0.1:<port> --server <host>:<port> --user <name>
                [--key-file <path>] [--host-key <fingerprint or public key>]...
```

| Option | Meaning |
| --- | --- |
| `--listen` | where the SOCKS5 proxy listens |
| `--server` | the SSH server; an IPv6 address in brackets, `[2001:db8::1]:22` |
| `--user` | the user to sign in as |
| `--key-file` | a private key, PEM or OpenSSH, to sign in with |
| `--host-key` | a host key that is accepted; may be given several times |

Secrets are never on the command line, which other programs can read. They come from the environment:

| Variable | Meaning |
| --- | --- |
| `V2PHER_SSH_PASSWORD` | the password; also given to a server that asks for it as a question (keyboard-interactive) |
| `V2PHER_SSH_KEY_PASSPHRASE` | the passphrase of the private key, when it has one |

Signing in is tried with the private key first, then with the password.

### Host keys

A `--host-key` value is one of

- a fingerprint as `ssh-keygen -lf` prints it: `SHA256:nThbg6kXUpJWGl7E1IGOCspRomTxdCARLviKw6E5SY8`
  (the old `MD5:aa:bb:...` form is read too);
- a whole public key as a line of `authorized_keys` or `known_hosts` has it: `ssh-ed25519 AAAAC3Nz...`.
  This is what the host key field of a desktop profile holds, one key per line, and what sing-box's
  `host_key` takes.

A value with several lines is read as several values. With whole keys only, the server is asked for a key
of one of their kinds, so that a server with several host keys shows the right one.

With no `--host-key` at all, the first key the server shows is accepted and its fingerprint is printed
(`no host key is set: accepted the server's host key ssh-ed25519 SHA256:...`); it is then the only key
accepted until the program ends. The desktop app does the same with an empty field (sing-box accepts any
key then).

### What it does

- It listens at once, and connects to the SSH server at once. A client that arrives before the SSH
  connection is there waits up to 10 seconds for it.
- SOCKS5 without authentication, `CONNECT` only, to a domain name, an IPv4 or an IPv6 address. A name is
  handed to the SSH server as it is, which looks it up; nothing is looked up on the device. Each
  connection is an SSH `direct-tcpip` channel. `BIND` and `UDP ASSOCIATE` are answered with "command not
  supported" (reply 7): an SSH server forwards TCP only.
- Every 30 seconds the server is asked whether it is still there (`keepalive@openssh.com`). When the
  connection drops, it connects again, waiting 1, 2, 4 ... up to 30 seconds between tries.
- It writes one line per event to standard output: `connected to ...`, `disconnected from ...: <why>`,
  `cannot connect to ...: <why>`. Never the password, never the addresses clients ask for.
- SIGTERM and SIGINT end it with code 0.

It ends by itself only when trying again cannot help; the last line it writes starts with `error:` and
says why:

| Code | When |
| --- | --- |
| 1 | the local port cannot be listened on |
| 2 | wrong arguments; a private key that cannot be read; a wrong or missing passphrase |
| 3 | the server refused the user, password or key |
| 4 | the server's host key is not one of the accepted ones |

A network failure never ends it.

### Tests

```
go test ./...
```

covers the SOCKS5 conversation, host key matching and the command line.

## dnstt-client

Unchanged from its source. Its command line, as the desktop app builds it:

```
libdnstt-client.so [-doh URL | -dot HOST:PORT | -udp HOST:PORT] -pubkey <64 hex digits> <domain> 127.0.0.1:<port>
```

It listens on the local address and carries every connection to it to the dnstt server, which hands it to
whatever stands behind it (a SOCKS or an SSH server); it is not a SOCKS proxy itself.

## The MasterDnsVPN client

Unchanged from its source. It reads a settings file (TOML) and a list of resolvers:

```
libmasterdns-client.so -config <settings.toml> [-resolvers <resolvers.txt>]
```

The settings the app sets over the sample file are `DOMAINS`, `DATA_ENCRYPTION_METHOD`, `ENCRYPTION_KEY`,
`PROTOCOL_TYPE = "SOCKS5"`, `LISTEN_IP`, `LISTEN_PORT`, `SOCKS5_AUTH = false`, `LOCAL_DNS_ENABLED = false`
and `INTERACTIVE_STATS_ENABLED = false`, as the desktop app does. The client writes beside its settings
file (the resolvers it found to work), so that folder has to be writable.

## Licences

The app redistributes these programs in binary form. The licence texts are in `licenses/`.

| What | Licence | Text |
| --- | --- | --- |
| The SSH helper (this folder) | the licence of v2pher for Android, `../LICENSE` | |
| `golang.org/x/crypto`, `golang.org/x/sys` (linked into the SSH helper) | BSD 3-Clause, Copyright 2009 The Go Authors | `licenses/golang-x-crypto-LICENSE.txt` |
| dnstt, by David Fifield | public domain (CC0 1.0) | `licenses/dnstt-COPYING.txt` |
| MasterDnsVPN, by MasterkinG32 (Amin Mahmoudi) | MIT | `licenses/MasterDnsVPN-LICENSE.txt` |

dnstt and MasterDnsVPN link Go libraries of their own, listed in the `go.mod` of each at the pinned commit
(dnstt: flynn/noise, refraction-networking/utls, xtaci/kcp-go and smux, golang.org/x/crypto and net, and
what those need; MasterDnsVPN: BurntSushi/toml, klauspost/compress, pierrec/lz4, golang.org/x/crypto and
sys). Their licences are BSD, MIT or Apache 2.0 style; their texts are not copied here.
