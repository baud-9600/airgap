<img src="docs/icon.svg" width="96" alt="Airgap icon" align="right">
<br/>

# Airgap

A minimal **Offline+ switch tracker** for the [Mudita Kompakt](https://mudita.com/), built for its E Ink screen: pure black on white, no animation, and strictly local data with no permissions beyond a silent background monitor.

Airgap is an independent project. It is not made by, affiliated with, or endorsed by Mudita.

<p>
  <img src="docs/screenshots/today.png" width="240" alt="Today">
  <img src="docs/screenshots/history.png" width="240" alt="History">
  <img src="docs/screenshots/ranks.png" width="240" alt="Ranks">
</p>

## What it does

- **Tracks the physical Offline+ switch automatically:** Watches MuditaOS's hardware switch broadcasts and settings inside a silent foreground monitor (so MediaTek DuraSpeed won't stop it while the screen is off).
- **Today (no scrolling):** Live `AIRGAPPED` / `CONNECTED` status, session duration, daily offline goal progress, streak, rank, and lifetime hours on one clean screen.
- **History (no scrolling):** 7-day and 30-day monochrome ink bar charts with a dotted daily-goal line, period stats (`Avg / day`, `Best day`, `Longest`), and a tappable **Sessions** log.
- **Ranks & Milestones:** Seven lifetime ranks (*First Static* → *Off-Grid Ghost*), ten unlockable monochrome milestone seals, and configurable daily offline goals (`30m` to `8h`).
- **Offline & private:** Zero network access, zero telemetry, all session history stored locally on the phone.

## Install

Download the APK from the [latest release](../../releases/latest), then sideload over ADB:

```sh
adb install Airgap-1.0.0.apk
```

Open **Airgap** once after installing to start the silent background monitor, then flip the Offline+ slider on the side of your Kompakt whenever you want to disconnect. Brief accidental flips under 10 seconds are ignored.

## Building

```sh
gradle assembleRelease
```

Needs JDK 17 and Android SDK 35 with build-tools 34. Without a `keystore.properties` (see `keystore.properties.example`), builds are signed with the debug key. Run unit tests with:

```sh
gradle testReleaseUnitTest
```

## License

[MIT License](LICENSE). Built with Mudita's [Mindful Design](https://github.com/mudita/MMD) library (Apache-2.0).
