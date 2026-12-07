# Navichy

[![CI](https://github.com/1ofx9/navichy/actions/workflows/ci.yml/badge.svg)](https://github.com/1ofx9/navichy/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/1ofx9/navichy?color=blue)](https://github.com/1ofx9/navichy/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Direct Navidrome / Subsonic source pack (`.mochypck`) for [Mochy Music](https://github.com/realidkroo/Mochy-Music). Connects straight to your server without a proxy or Docker container.

## Features

- Subsonic `v1.16.1` client supporting MD5 token auth and legacy hex password fallback
- Hi-Res / original (`raw`), FLAC transcode, Opus `192 kbps`, `320 kbps` MP3, and `128 kbps` MP3 streams
- Synced LRC lyrics with plain-text fallback
- Album covers, artist images, and track metadata (credits, genres, release year, label, notes, ISRC)
- Accepts bare domains, trailing `/`, `/app`, `/rest`, and LAN/Tailscale addresses

Mochy 10+ ships a built-in Navidrome integration for audio and library sync; Navichy works alongside it if you also want Subsonic lyrics, track metadata, and cover art.

## Setup

### Mochy 9.0+ / 10+ (`.mochypck`)
1. Download `navichy.mochypck` from [Releases](https://github.com/1ofx9/navichy/releases).
2. Open **Settings -> Modules -> Module packs (.mochypck)** and add `navichy.mochypck`.
3. Enable **Navichy**. For `http://`, LAN, or `100.x.x.x` Tailscale servers:
   - **Mochy 10+**: enable **Local network & Tailscale** and **Allow HTTP** under **Settings -> Security & privacy** (and/or the **Local network & Tailscale** toggle on Navichy's page).
   - **Mochy 9.x**: enable **Local network & Tailscale** on Navichy's module page.
4. Enter `Server URL`, `Username`, `Password`, `Auth mode`, and preferred `Stream`.

### Mochy 8.x (`.mochyymodule.zip`)
Mochy 8.x requires `module.apk` to be signed with Mochy's key (`../Mochy-Music`):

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
