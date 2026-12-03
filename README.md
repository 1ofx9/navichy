# Navichy

[![CI](https://github.com/1ofx9/navichy/actions/workflows/ci.yml/badge.svg)](https://github.com/1ofx9/navichy/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/1ofx9/navichy?color=blue)](https://github.com/1ofx9/navichy/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Direct Navidrome / Subsonic module for [Mochy Music](https://github.com/realidkroo/Mochy-Music). Connects straight from the app to your server without a proxy or Docker container.

## Features

- Direct Subsonic API `v1.16.1` client running on `ModuleHost.http()`
- Salted MD5 token auth (`md5(password + salt)` computed client-side)
- Hi-Res / Lossless (`format=raw`), `320 kbps`, and `128 kbps` streams
- Synced LRC lyrics via OpenSubsonic `getLyricsBySongId` (with `getLyrics` fallback)
- Track metadata (album, release year, genre, ISRC, and cover art)
- Works with Mochy's **Local network & Tailscale** toggle for LAN and `100.x.x.x` addresses

## Setup

### Mochy 9.0+ (`.mochypck`)
1. Download `navichy.mochypck` from [Releases](https://github.com/1ofx9/navichy/releases) or paste `https://github.com/1ofx9/navichy` into Mochy.
2. Open **Settings -> Modules -> Module packs (.mochypck)** and add `navichy.mochypck`.
3. Enable **Navichy** (and **Local network & Tailscale** if using a LAN or `100.x.x.x` Tailscale IP).
4. Fill in **Options** (`Server URL`, `Username`, `Password`, `Stream`).

### Mochy 8.5.2 Debug Testing (`navichy-debug.mochyymodule.zip`)
Debug builds match Mochy's `CodeModules` signature check when built with the same `~/.android/debug.keystore` as your Mochy debug APK.

1. Download or build `navichy-debug.mochyymodule.zip` locally with your Mochy checkout (`-PmochyDir=../Mochy-Music`).
2. Add it via **Settings -> Modules -> Add a module -> Add from a file**.
3. Enable **Navichy**, turn on **Local network & Tailscale** (for LAN/Tailscale), and enter your **Options**.

## Building

Requires JDK 21, Gradle 9.3.1, and Android SDK (API 36).

```bash
# Build debug module zip against a local Mochy-Music checkout
gradle :module:test :app:moduleZipDebug -PmochyDir=../Mochy-Music

# Build .mochypck against mochypck
gradle :module:test :app:assembleRelease
mochypck compile --spec pack.json --apk app/build/outputs/apk/release/app-release-unsigned.apk --out dist/navichy.mochypck
mochypck verify dist/navichy.mochypck
```

## License

[MIT](LICENSE)
