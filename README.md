<p align="center">
<img src="fastlane/metadata/android/en-US/images/icon.png" alt="TetherPlay icon" width="160" />

<div align="center">

# TetherPlay

**A YouTube-focused video experience for Android.**

A community-developed app built on NewPipe, with a refreshed interface and YouTube account sign-in.
<p align="center">
<a href="https://github.com/Nadib330/TetherPlay/releases" alt="GitHub TetherPlay releases"><img src="https://img.shields.io/github/v/release/Nadib330/TetherPlay.svg?style=flat-square&labelColor=black&color=orange" ></a>
 
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg?style=flat-square&labelColor=black&color=blue)](https://www.gnu.org/licenses/gpl-3.0)

</div>

---

## About

TetherPlay is an Android video app derived from [NewPipe](https://github.com/TeamNewPipe/NewPipe). It builds on NewPipe's open-source video experience while developing its own identity and user interface.

TetherPlay also includes YouTube account sign-in. Its sign-in flow was adapted from work in [Metrolist](https://github.com/mostafaalagamy/Metrolist).

TetherPlay is an independent community project. It is not affiliated with, endorsed by, or an official client of YouTube or Google.

<div align="center">
 
<h2 id="screenshots">Screenshots</h2>

<img src="fastlane/metadata/android/en-US/images/screenshots/screenshot_1.png" alt="Home screen" width="30%" />
<img src="fastlane/metadata/android/en-US/images/screenshots/screenshot_2.png" alt="Profile screen" width="30%" />
<img src="fastlane/metadata/android/en-US/images/screenshots/screenshot_3.png" alt="Video player screen" width="30%" />
<img src="fastlane/metadata/android/en-US/images/screenshots/screenshot_4.png" alt="Listen together screen" width="30%" />
<img src="fastlane/metadata/android/en-US/images/screenshots/screenshot_5.png" alt="Player screen" width="30%" />
<img src="fastlane/metadata/android/en-US/images/screenshots/screenshot_6.png" alt="Player lyrics screen" width="30%" />

</div>

<!--
<div align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/00.png" width="180" alt="TetherPlay screenshot">
</div>
-->

## Supported service

- **YouTube** — browse and search video content, open channels and playlists, and watch videos.

Availability of individual features depends on the current app build and changes made by the service.

## Features

TetherPlay builds on NewPipe's video-player and browsing foundation. The project includes or builds upon capabilities such as:

- Video discovery and search
- Channel and playlist browsing
- Video playback
- Background audio playback
- Popup / floating playback
- Video queues and local playlists
- Video and audio downloads, where supported by the current build
- YouTube account sign-in

Some features may behave differently from the original NewPipe implementation. This README describes TetherPlay, not the complete feature set of upstream NewPipe.

## Technical background

TetherPlay is based on the open-source [NewPipe](https://github.com/TeamNewPipe/NewPipe) project. NewPipe's work provides the foundation for media extraction and playback.

The YouTube sign-in implementation is adapted from [Metrolist](https://github.com/mostafaalagamy/Metrolist). The project retains the relevant upstream licensing obligations and credits the projects whose code it uses.

## Installation

1. Open the project's [Releases](../../releases) page.
2. Download the APK for the release you want to install.
3. Install the APK on your Android device. You may need to allow installation from the source used to download it.

For development builds, use the instructions and artifacts provided by the relevant release or workflow.

### Updating

Install a newer build using the same distribution source and signing key as your existing installation. If Android reports a signature conflict, the APK was likely signed with a different key. Back up any app data you need before uninstalling an existing build.

## Reporting issues

Found a bug or have a suggestion? Please check existing reports and open an issue using the project's [GitHub Issues](../../issues) page. Include your app version, Android version, steps to reproduce the issue, and relevant logs or screenshots where appropriate.

## Credits

TetherPlay would not exist without the work of open-source projects and their contributors.

- **[NewPipe](https://github.com/TeamNewPipe/NewPipe)** — the upstream Android video application and foundation for TetherPlay.
- **[Metrolist](https://github.com/mostafaalagamy/Metrolist)** — source of the sign-in flow adapted for TetherPlay.

Please refer to the respective projects for their licenses, notices, and contribution history.

<div align="center">

<h1><a id="download-now"></a>Download now</h1>

<h3>Android</h3>
<p>
  <a href="https://github.com/nadib330/TetherPlay/releases/latest/download/universal-release.apk"><img alt="Download the Android APK" src="assets/badges/platform/android-stable.svg"></a>
</p>
<p>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/Nadib330/TetherPlay/"><img alt="Add Metrolist to Obtainium" src="assets/badges/platform/store-obtainium.svg"></a>
  </div>
  
## License

TetherPlay is distributed under the **GNU General Public License v3.0 (GPL-3.0)**, in accordance with the licensing requirements of its GPL-licensed upstream code.

See the repository's `LICENSE` file for the applicable license text and notices.
