# Navichy

Navidrome / Subsonic source pack (`.mochypck`) for [Mochy Music](https://github.com/realidkroo/Mochy-Music). Connects directly from the app without a proxy or Docker container.

## Features

- Direct Subsonic API v1.16.1 client with salted MD5 token authentication
- Audio streaming (`hires` / `lossless` raw stream, `320` kbps, `128` kbps)
- OpenSubsonic synced LRC lyrics (`getLyricsBySongId`) with `getLyrics` fallback
- Track metadata (album, release year, genre, ISRC, cover art)
- In-app module settings (`Server URL`, `Username`, `Password`, `Stream` quality)

## Installation

1. Download `navichy.mochypck` from [Releases](https://github.com/1ofx9/navichy/releases), or paste `https://github.com/1ofx9/navichy` into Mochy.
2. Open **Settings -> Modules -> Module packs (.mochypck)** and install it.
3. Enable **Navichy** (and **Local network & Tailscale** if connecting to a LAN or `100.x.x.x` Tailscale address).
4. Enter your **Server URL**, **Username**, and **Password** under **Options**.

## Building

Requires JDK 21, Gradle 9.3.1, Android SDK (API 36), and [`mochypck`](https://github.com/realidkroo/mochypck).

```bash
gradle :module:test
gradle :app:assembleRelease

mochypck compile --spec pack.json --apk app/build/outputs/apk/release/app-release-unsigned.apk --out dist/navichy.mochypck
mochypck verify dist/navichy.mochypck
```

## License

[MIT](LICENSE)
