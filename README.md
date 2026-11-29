# Navichy

Navidrome / Subsonic module for [Mochy Music](https://github.com/realidkroo/Mochy-Music). Connects directly from the app without a proxy or Docker container.

## Features

- Direct Subsonic API v1.16.1 client with salted MD5 token authentication
- Audio streaming (`hires` / `lossless` raw stream, `320` kbps, `128` kbps)
- OpenSubsonic synced LRC lyrics (`getLyricsBySongId`) with `getLyrics` fallback
- Track metadata (album, release year, genre, ISRC, cover art)
- In-app module settings (`Server URL`, `Username`, `Password`, `Stream` quality)

## Installation

### Mochy 9.0+ (`.mochypck`)
1. Download `navichy.mochypck` from [Releases](https://github.com/1ofx9/navichy/releases) or add `https://github.com/1ofx9/navichy`.
2. Open **Settings -> Modules -> Module packs (.mochypck)** and install it.
3. Enable **Navichy** (and **Local network & Tailscale** if connecting to a LAN or `100.x.x.x` Tailscale address).
4. Enter your **Server URL**, **Username**, and **Password** under **Options**.

### Mochy 8.5.2 (`.mochyymodule.zip`)
Mochy 8.5.2 requires `module.apk` inside a `.mochyymodule.zip` to be signed with the same key as the Mochy APK (`signedLikeMochy`).

- Official Mochy builds require `module.apk` to be signed with Mochy's key.
- Self-signed Mochy builds can auto-sign releases by adding repository Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) before tagging a release, producing `navichy.mochyymodule.zip`.

## Building

Requires JDK 21, Gradle 9.3.1, Android SDK (API 36), and [`mochypck`](https://github.com/realidkroo/mochypck).

```bash
gradle :module:test
gradle :app:assembleRelease

mochypck compile --spec pack.json --apk app/build/outputs/apk/release/app-release-unsigned.apk --out dist/navichy.mochypck
mochypck verify dist/navichy.mochypck

python scripts/build.py
```

## License

[MIT](LICENSE)
