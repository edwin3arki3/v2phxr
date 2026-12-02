# v2pher for Android

The Android version of [v2pher](https://github.com/edwin3arki3/v2phxr), a personal VPN and proxy client.

Download the APK from the [releases](https://github.com/edwin3arki3/v2phxr/releases): the ones named
"v2pher for Android". Most phones want the `arm64-v8a` file; the
`universal` file runs on every supported device and is larger. Android 10 or newer.

## Where it comes from

v2pher for Android is a fork of [PattNG](https://github.com/patterniha/PattNG) by @patterniha, which is
itself a fork of [v2rayNG](https://github.com/2dust/v2rayNG) by 2dust. The Xray core, the Aether core,
cipher suites and finalmask all come from PattNG; the desktop v2pher is a fork of PattNG's desktop
sibling, PattN. The work of both projects is theirs, and this fork keeps their licence:
[GPL-3.0](LICENSE). This folder started as PattNG `my-releases` at commit `3120573a`.

## Building

Everything is built by GitHub Actions (`.github/workflows/android.yml`): a push to `main` that touches
`android/` builds and tests the app and keeps the APKs as artifacts of the run; a tag
`android-v<version>` also publishes them as a release, with `docs/release-notes/<tag>.md` as its notes.

The Xray core, the Aether core and the tun library are built from other repositories, each at the point
`deps.env` names (they are PattNG's submodules).

Releases are signed with a key kept in the repository's secrets: `APP_KEYSTORE_BASE64` (the keystore
file, base64), `APP_KEYSTORE_PASSWORD`, `APP_KEYSTORE_ALIAS` and, if the key has a password of its own,
`APP_KEY_PASSWORD`. Without them a build is signed with a throwaway key, and a release is refused.
