# Navichy

[![CI](https://github.com/1ofx9/navichy/actions/workflows/ci.yml/badge.svg)](https://github.com/1ofx9/navichy/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/1ofx9/navichy?color=blue)](https://github.com/1ofx9/navichy/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Direct Navidrome / Subsonic source pack (`.mochypck`) for [Mochy Music](https://github.com/realidkroo/Mochy-Music). Connects straight from the app to your server without a proxy or Docker container.

## Features

- Direct Subsonic API `v1.16.1` client running on `ModuleHost.http()`
- Salted MD5 token auth (`md5(password + salt)` computed client-side)
- Hi-Res / Lossless (`format=raw`), `320 kbps`, and `128 kbps` streams
- Synced LRC lyrics via OpenSubsonic `getLyricsBySongId` (with `getLyrics` fallback)
- Album cover art and artist images (`CoverModule`)
- OpenSubsonic track metadata (album, release year, genres, credits, record label, album notes, ISRC, and cover art)
- Works with Mochy's **Local network & Tailscale** toggle for LAN and `100.x.x.x` addresses

## Setup

### Mochy 9.0+ (`.mochypck`)
1. Download `navichy.mochypck` from [Releases](https://github.com/1ofx9/navichy/releases) or paste `https://github.com/1ofx9/navichy` into Mochy.
2. Open **Settings -> Modules -> Module packs (.mochypck)** and add `navichy.mochypck`.
3. Enable **Navichy** (and **Local network & Tailscale** if using a LAN or `100.x.x.x` Tailscale IP).
4. Fill in **Options** (`Server URL`, `Username`, `Password`, `Stream`).

### Mochy 8.x (`.mochyymodule.zip`)
Mochy 8.x requires `module.apk` inside a `.mochyymodule.zip` to be signed with Mochy's own key (`signedLikeMochy`). With a local Mochy checkout (`../Mochy-Music`), maintainers can build a signed zip directly:

```bash
gradle :app:moduleZipRelease -PmochyDir=../Mochy-Music
gradle :app:moduleZipDebug -PmochyDir=../Mochy-Music
```

## Building `.mochypck`

Requires JDK 21, Gradle 9.3.1, Android SDK (API 36), and [`mochypck`](https://github.com/realidkroo/mochypck).

```bash
gradle :module:test :app:assembleRelease

mochypck compile --spec pack.json --apk app/build/outputs/apk/release/app-release-unsigned.apk --out dist/navichy.mochypck
mochypck verify dist/navichy.mochypck
```

## License

[MIT](LICENSE)
