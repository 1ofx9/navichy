# Navichy

[![CI](https://github.com/1ofx9/navichy/actions/workflows/ci.yml/badge.svg)](https://github.com/1ofx9/navichy/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/1ofx9/navichy?color=blue)](https://github.com/1ofx9/navichy/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A client-side **Navidrome / Subsonic** source pack (`.mochypck`) for [Mochy Music](https://github.com/realidkroo/Mochy-Music). Connects directly from your phone to your music server with no Docker container, proxy, or backend deployment.

## Features

- **Zero Server / Zero Proxy**: Runs directly inside Mochy using `ModuleHost.http()` and Subsonic REST API `v1.16.1`.
- **Salted MD5 Token Auth**: Computes `md5(password + salt)` on-device so raw passwords are never sent in URLs.
- **Lossless & Transcoded Streaming**: Supports `Hi-Res / Source` (`format=raw`), `Lossless`, `High (320 kbps)`, and `Low (128 kbps)`.
- **Synced Lyrics**: Uses OpenSubsonic `getLyricsBySongId` (formatted to LRC) and falls back to `getLyrics`.
- **Song Info & Artwork**: Provides album, release year, genre, ISRC, and 800px cover art URLs.
- **Tailscale & LAN Friendly**: Compatible with Mochy's **Local network & Tailscale** toggle for `100.x.x.x` Tailscale and home LAN servers.

## Requirements

- **Mochy Music** with Module Packs (`.mochypck`) support (`9.0.0+`).
- Any **Navidrome** or **Subsonic-compatible** server.

## Installation & Setup

1. Download `navichy.mochypck` from [Releases](https://github.com/1ofx9/navichy/releases) (or paste `https://github.com/1ofx9/navichy` directly into Mochy).
2. In Mochy, go to **Settings -> Modules -> Module packs (.mochypck)** and add `navichy.mochypck`.
3. Turn on **Enable**.
4. If your server is on your home LAN or Tailscale (`100.x.x.x`), turn on **Local network & Tailscale**.
5. Under **Options**, fill in your server details:

| Option | Example / Values | Description |
|---|---|---|
| **Server URL** | `https://music.example.com` or `http://100.x.x.x:4533` | Navidrome / Subsonic base URL |
| **Username** | `admin` | Subsonic username |
| **Password** | `••••••••` | Subsonic password (hashed locally) |
| **Stream** | `Hi-Res / Source`, `Lossless`, `High (320 kbps)`, `Low (128 kbps)` | Preferred stream quality |

## Project Layout

```text
navichy/
├── module/         # Kotlin Subsonic client, NavidromeModule, and unit tests
├── app/            # Android APK wrapper bundling NavidromeModule and mochypck bridge
├── assets/         # Pack icon
└── pack.json       # mochypck specification
```

## Building Locally

Requires **JDK 21**, **Gradle 9.3.1**, **Android SDK (API 36)**, and [`mochypck`](https://github.com/realidkroo/mochypck).

```bash
# Run unit tests
gradle :module:test

# Build the provider APK
gradle :app:assembleRelease

# Compile and verify navichy.mochypck
mochypck compile --spec pack.json --apk app/build/outputs/apk/release/app-release-unsigned.apk --out dist/navichy.mochypck
mochypck verify dist/navichy.mochypck
```

## License

[MIT](LICENSE)
