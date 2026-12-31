# Findroid TV

Findroid TV is an unofficial, experimental Android TV fork of [Findroid](https://github.com/jarnedemeulemeester/findroid). `darvilp` maintains this fork. The upstream Findroid project does not support or endorse it.

For a first install or an upgrade from a prerelease, sideload the signed APK from [this fork’s latest release](https://github.com/darvilp/findroid/releases/latest). Install over the existing app to keep your profile and preferences. Most current TVs use the `arm64-v8a` APK. Older or 32-bit TVs use `armeabi-v7a`. If you do not know the device ABI, use the larger universal APK. The `x86` and `x86_64` APKs target emulators.

Starting with v1.2.1-atv.5, Findroid TV checks for stable updates from `darvilp/findroid` when you reach Home, at most once a day. In **Settings**, choose **Check for updates** or turn off **Check daily on startup**. Downloads require your approval. The app checks the APK digest, package, version and signer before handing it to Android for installation. If prompted, allow Findroid TV as an installation source, return to Findroid TV, and select **Install**. TVs that restrict installation can still use the sideload method.

Update checks contact GitHub, which receives network information such as your IP address. Findroid TV sends no Jellyfin account details, credentials or watch history to GitHub.

With multiple users saved on the current server, Findroid TV asks who’s watching when you start the app. To sign in as the last user instead, turn off **Ask who’s watching at startup** in **Settings → Interface**. A single saved user signs in automatically.

[Report Android TV feedback](https://github.com/darvilp/findroid/issues/new?template=android-tv-feedback.yml).

---

## Upstream Findroid information

The information below comes from the [official Findroid project](https://github.com/jarnedemeulemeester/findroid). The store badges install official Findroid, not the experimental Findroid TV fork.

![Findroid banner](images/findroid-banner.png)

### Findroid
![GitHub release (with filter)](https://img.shields.io/github/v/release/jarnedemeulemeester/findroid?style=for-the-badge)
![GitHub repo stars](https://img.shields.io/github/stars/jarnedemeulemeester/findroid?style=for-the-badge)
![GitHub issues](https://img.shields.io/github/issues/jarnedemeulemeester/findroid?style=for-the-badge)
![GitHub pull requests](https://img.shields.io/github/issues-pr/jarnedemeulemeester/findroid?style=for-the-badge)
![GitHub all releases](https://img.shields.io/github/downloads/jarnedemeulemeester/findroid/total?style=for-the-badge)
![GitHub](https://img.shields.io/github/license/jarnedemeulemeester/findroid?style=for-the-badge)

Findroid is third-party Android application for Jellyfin that provides a native user interface to browse and play movies and series.

Findroid requires Jellyfin server version 12.0 or higher.

I am developing this application in my spare time.

**This project is in its early stages so expect bugs.**

[<img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" alt="Get it on Google Play" height="80">](https://play.google.com/store/apps/details?id=dev.jdtech.jellyfin)
[<img src="https://user-images.githubusercontent.com/32322857/219019331-027a6775-7362-44bb-a026-281f71e9b37b.png" alt="Available at Amazon Appstore" height="80">](https://www.amazon.com/gp/product/B0BTWC8DNZ)
[<img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="80">](https://f-droid.org/packages/dev.jdtech.jellyfin)
[<img src="https://gitlab.com/IzzyOnDroid/repo/-/raw/master/assets/IzzyOnDroid.png" alt="Get it on IzzyOnDroid" height="80">](https://apt.izzysoft.de/fdroid/index/apk/dev.jdtech.jellyfin)

### Screenshots
| Home                                | Library                             | Movie                           | Season                            | Episode                             |
|-------------------------------------|-------------------------------------|---------------------------------|-----------------------------------|-------------------------------------|
| ![Home](fastlane/metadata/android/en-US/images/phoneScreenshots/1_en-US.png) | ![Library](fastlane/metadata/android/en-US/images/phoneScreenshots/2_en-US.png) | ![Movie](fastlane/metadata/android/en-US/images/phoneScreenshots/3_en-US.png) | ![Season](fastlane/metadata/android/en-US/images/phoneScreenshots/4_en-US.png) | ![Episode](fastlane/metadata/android/en-US/images/phoneScreenshots/5_en-US.png) |

### Features
- Completely native interface
- Supported media items: movies, series, seasons, episodes 
  - Direct play only (server-side transcoding is planned)
- Offline playback / downloads
- ExoPlayer
  - Video codecs: H.263, H.264, H.265, VP8, VP9, AV1 
    - Support depends on Android device
  - Audio codecs: Vorbis, Opus, FLAC, ALAC, PCM, MP3, AAC, AC-3, E-AC-3, DTS, DTS-HD, TrueHD 
    - Support provided by ExoPlayer FFmpeg extension
  - Subtitle codecs: SRT, VTT, SSA/ASS, PGSSUB
    - SSA/ASS has limited styling support see [this issue](https://github.com/google/ExoPlayer/issues/8435)
- mpv
  - Container formats: mkv, mov, mp4, avi
  - Video codecs: H.264, H.265, H.266, VP8, VP9, AV1
  - Audio codecs: Opus, FLAC, MP3, AAC, AC-3, E-AC-3, TrueHD, DTS, DTS-HD
  - Subtitle codecs: SRT, VTT, SSA/ASS, DVDSUB
  - Optionally force software decoding when hardware decoding has issues.
- Picture-in-picture mode
- Media chapters
  - Timeline markers
  - Chapter navigation gestures
- Trickplay
- Media segments
  - Skip button
  - Auto skip

## Project scope

[Upstream Findroid's scope](docs/scope.md) covers movies and TV shows from official Jellyfin servers. This fork also exposes video channels through Jellyfin's standard channel API on phone and TV.

### Translating
[JDTech Weblate](https://weblate.jdtech.dev) is a self-hosted instance of Weblate where you can translate this project and future projects of mine.

### Questions?
We have a [Discord server](https://discord.gg/tg5VvTFwTV) to discuss future development or ask general questions.

### License
This project is licensed under [GPLv3](LICENSE).

The logo is a combination of the Jellyfin logo and the Android robot.

The Android robot is reproduced or modified from work created and shared by Google and used according to terms described in the Creative Commons 3.0 Attribution License.

Android is a trademark of Google LLC.

Google Play and the Google Play logo are trademarks of Google LLC.
