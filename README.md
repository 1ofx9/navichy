# Navichy

[![CI](https://github.com/1ofx9/navichy/actions/workflows/ci.yml/badge.svg)](https://github.com/1ofx9/navichy/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/1ofx9/navichy?color=blue)](https://github.com/1ofx9/navichy/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Direct Navidrome / Subsonic source pack (`.mochypck`) for [Mochy Music](https://github.com/realidkroo/Mochy-Music). Connects straight from the app to your server without a proxy or Docker container.

## Features

- Direct Subsonic API `v1.16.1` client running on `ModuleHost.http()`
- Salted MD5 token auth (`md5(password + salt)`) plus Legacy hex-password (`p=enc:...`) option
- Hi-Res / Original (`format=raw`), FLAC transcode (`format=flac`), Opus `192 kbps`, `320 kbps` MP3, and `128 kbps` MP3 streams
- Synced LRC lyrics via OpenSubsonic `getLyricsBySongId` (with `getLyrics` fallback)
- Album cover art and artist images (`CoverModule`)
- OpenSubsonic track metadata (album, release year, genres, credits, record label, album notes, ISRC, and cover art)
- Automatic HTTP inference & `/app` / `/rest` URL cleanup for Tailscale and LAN servers

> **Note for Mochy 10+:** Mochy Beta 10 includes an official Navidrome integration (`AudioSource` + library sync), while **Navichy** additionally provides **Lyrics (`getLyricsBySongId` / `getLyrics`), Track Metadata (`contributors`, `isrc`, `genres`), and Cover Art (`CoverModule`)** alongside audio streaming.

## Setup

### Mochy 9.0+ / 10+ (`.mochypck`)
1. Download `navichy.mochypck` from [Releases](https://github.com/1ofx9/navichy/releases) or paste `https://github.com/1ofx9/navichy` into Mochy.
2. Open **Settings -> Modules -> Module packs (.mochypck)** and add `navichy.mochypck`.
3. Enable **Navichy**. For LAN, `http://`, or `100.x.x.x` Tailscale servers:
   - On **Mochy 10+**: enable **Local network & Tailscale** and **Allow HTTP** under **Settings -> Security & privacy**.
   - On **Mochy 9.x**: enable **Local network & Tailscale** on the Navichy module page.
4. Fill in **Options** (`Server URL`, `Username`, `Password`, `Auth mode`, `Stream`).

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
