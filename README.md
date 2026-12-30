<div align="center">

# HyperGesture

**Seamless gesture navigation for third-party launchers on Xiaomi HyperOS.**

Keep Nova, Niagara, Lawnchair, or any launcher you prefer—without losing edge gestures or rooting your phone.

[![Latest Release](https://img.shields.io/github/v/release/Rohith-E-S/HyperGesture?style=flat-square&label=release&color=2C5EA8)](https://github.com/Rohith-E-S/HyperGesture/releases/latest)
[![Fork CI](https://img.shields.io/github/actions/workflow/status/Rohith-E-S/HyperGesture/fork-ci.yaml?branch=main&style=flat-square&label=CI)](https://github.com/Rohith-E-S/HyperGesture/actions/workflows/fork-ci.yaml)
[![Gesture E2E](https://img.shields.io/github/actions/workflow/status/Rohith-E-S/HyperGesture/e2e.yaml?branch=main&style=flat-square&label=E2E)](https://github.com/Rohith-E-S/HyperGesture/actions/workflows/e2e.yaml)
[![Android](https://img.shields.io/badge/Android-11%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#requirements)
[![License](https://img.shields.io/badge/license-GPL--3.0--or--later-4A5B72?style=flat-square)](LICENSE)

[**Download APK**](https://github.com/Rohith-E-S/HyperGesture/releases/latest) · [**Setup**](#install--setup) · [**Privacy & Security**](#privacy--security) · [**Development**](docs/development.md)

</div>

---

## Why HyperGesture

Xiaomi HyperOS locks system gesture navigation to its stock launcher. Switching to a third-party launcher like Nova, Niagara, or Lawnchair forces you back to the 3-button navigation bar—and HyperOS resets gesture mode again on reboots and launcher changes.

HyperGesture makes third-party launchers feel native on HyperOS without root, permanent system edits, or a computer:

- **Use any launcher** — Smooth Back, Home, Recents, app switching, and Circle to Search overlays work over any home screen on Android 11+.
- **No root required** — Runs through standard Android Accessibility APIs, with optional [Shizuku](https://shizuku.rikka.app/download/) automation via Wireless Debugging.
- **Keeps the 3-button bar out of the way** — On HyperOS, Shizuku can hide the 3-button bar directly and automatically re-hide it after reboots or launcher changes.
- **Banking-app friendly** — A Control Center tile pauses gestures in one tap and restores your navigation buttons; with Shizuku, it also toggles off the accessibility service until your next tap.
- **Private & verifiable** — Zero ads, zero analytics, zero screen reading. Every release is signed in CI, published with a SHA-256 checksum, and gated behind emulator end-to-end gesture tests.

## Screenshots

| Walkthrough | Home | Updates (Obtainium) |
| :---: | :---: | :---: |
| <img src="docs/screenshots/walkthrough.png" alt="Interactive first-run walkthrough" width="240" /> | <img src="docs/screenshots/home.png" alt="Home screen" width="240" /> | <img src="docs/screenshots/updates.png" alt="Updates screen with Obtainium deep link" width="240" /> |

| Setup (Shizuku) | Setup (No Shizuku) |
| :---: | :---: |
| <img src="docs/screenshots/setup-shizuku.png" alt="Shizuku setup tab" width="240" /> | <img src="docs/screenshots/setup-manual.png" alt="Manual no-Shizuku setup tab" width="240" /> |

## Gestures

| Gesture | Action |
| --- | --- |
| Swipe inward from the left or right edge | Back |
| Swipe up from the bottom edge | Home |
| Swipe up from the bottom edge and hold | Recents |
| Swipe right or left along the bottom edge | Previous or next app *(on by default; requires usage access)* |
| Touch and hold the center of the bottom edge | Circle to Search *(on by default)* |

- **Landscape protection:** In landscape, the first bottom swipe displays a confirmation pill and a second swipe within 2 seconds goes Home so games and videos aren't accidentally dismissed.
- **Customizable:** Independent left and right edge widths, swipe distances, hold delays, landscape confirmation, and vibration feedback are configurable under **Gesture settings**.
- **Live edge preview:** Dragging the **Left edge width**, **Right edge width**, **Side swipe**, or **Bottom swipe** sliders in **Gesture settings** displays translucent highlights directly along the phone's actual display edges, matching your active sides, rounded corners, and cutouts.

## Requirements

- **Android 11 (API 30) or later** (designed for Xiaomi HyperOS; core gestures also work on generic Android).
- **[Shizuku](https://shizuku.rikka.app/download/)** *(strongly recommended)* — Required for one-tap permission setup, hiding and recovering the 3-button bar on HyperOS, and the 1-tap accessibility pause for banking apps.

## Install & setup

1. Download **`hypergesture.apk`** (and optionally verify **`hypergesture.apk.sha256`**) from [**the latest release**](https://github.com/Rohith-E-S/HyperGesture/releases/latest).
2. Open HyperGesture and follow the guided first-run walkthrough—or switch between the **Shizuku** and **No Shizuku** tabs in **Setup** anytime.

### Recommended: with Shizuku

Start [Shizuku](https://shizuku.rikka.app/download/) once (Wireless Debugging works directly on the phone—no computer needed), then:

1. In HyperGesture, stay on the **Shizuku** tab and grant **Use Shizuku**. HyperGesture automatically enables **Allow restricted settings** (Android 13+) and **Accessibility** (plus the battery optimization exemption off HyperOS).
2. On HyperOS, manually enable **Autostart** and set **Battery: no restrictions**—HyperOS does not allow Shizuku to change those two settings.
3. Add the **HyperGesture** Control Center tile as your quick safety toggle.
4. *(Optional, HyperOS)* Hide the 3-button bar and turn on **Hide 3-button bar permanently** in Setup.

### Without Shizuku: manual setup

Switch to the **No Shizuku** tab in Setup (or choose **Set up manually** in the walkthrough):

1. Open **App info › ⋮ › Allow restricted settings** (Android 13+). Accessibility remains greyed out until this is allowed.
2. Enable **HyperGesture** under **Settings › Accessibility**.
3. On HyperOS, enable **Autostart** and set **Battery: no restrictions** in App info.
4. Add the **HyperGesture** Control Center tile.

> [!NOTE]
> Without Shizuku, hiding the 3-button bar, keeping it hidden after reboots, one-tap permission setup, and the 1-tap accessibility pause for banking apps are unavailable or require manual steps. On non-rooted devices, Shizuku must be restarted after each reboot.

## Banking & payment apps

Some banking and payment apps refuse to run while any accessibility service is active.

- Add the **HyperGesture** tile to Control Center during setup.
- Tap it before opening a banking app to pause edge gestures and bring back the navigation buttons.
- With Shizuku enabled, the same tap also disables the accessibility service itself and re-enables both on the next tap.

## Keeping the 3-button bar hidden (HyperOS)

HyperOS automatically reverts to 3-button navigation after reboots and launcher changes. Once **Accessibility**, **Autostart**, and **Battery** setup are complete, turning on **Hide 3-button bar permanently** in Setup uses Shizuku to re-apply gesture mode automatically.

> [!TIP]
> Allow notification permission for **Gestures-off alert** (Android 13+) so HyperGesture can show a direct **Turn on** shortcut if HyperOS ever stops the accessibility service.

## Languages

HyperGesture is available in English, Simplified Chinese (`zh-rCN`), Spanish (`es`), and Brazilian Portuguese (`pt-rBR`). Translation guidelines live in [docs/development.md](docs/development.md#localization).

## Privacy & security

HyperGesture is built to stay strictly minimal and auditable:

- **No screen reading:** The accessibility service declares `android:canRetrieveWindowContent="false"` and registers no accessibility event types—it never reads window content, app data, or keystrokes.
- **No unnecessary overlay permission:** Edge touch strips use `TYPE_ACCESSIBILITY_OVERLAY`, so the app never requests the broad "draw over other apps" permission.
- **Offline by default:** No ads, no analytics, and no telemetry. The only networking code is the **opt-in** GitHub update check (off by default), which queries the latest release once a day on app open, verifies the published SHA-256 checksum, and blocks redirects outside GitHub hosts.
- **Local diagnostics:** Everything in **Troubleshooting** stays on your device unless you explicitly copy a report.
- **Transparent Shizuku usage:** Opt-in navigation recovery may adjust the phantom-process monitor setting while enabled so Android does not reap Shizuku's server while the screen is off. Turning the toggle off restores system defaults on a best-effort basis via the same Shizuku shell.
- **Signed, CI-verified releases:** Releases are built and signed in [Fork Release](.github/workflows/fork-release.yaml), verified with `apksigner`, published alongside `hypergesture.apk.sha256`, and gated on passing [Gesture E2E](.github/workflows/e2e.yaml) emulator suites on `main`.

## Quality & development

Every pull request and push to `main` is verified by:

- **[Fork CI](.github/workflows/fork-ci.yaml):** `spotlessCheck`, Android lint (`warningsAsErrors`), JVM unit tests, and debug build.
- **[Gesture E2E](.github/workflows/e2e.yaml):** Emulator-driven gesture suites covering navigation, back-revert, app switching, Circle to Search, landscape confirmation, and status refresh.

For architecture, repo layout, build commands, and contributing guidelines, see [docs/development.md](docs/development.md).

## Contributors

- **Rohith-E-S** ([@Rohith-E-S](https://github.com/Rohith-E-S)) — Shizuku integration, navigation bar recovery, app switch animation, Control Center tile, walkthrough & UI redesign
- **Henrique Almeida** ([@h3nc4](https://github.com/h3nc4)) — Core gesture engine and architecture
- **Victor Eduardo** ([@victoresidoro](https://github.com/victoresidoro)) — Circle to Search, edge-to-edge & wrapping labels

Circle to Search launching is inspired by [MiCTS](https://github.com/parallelcc/MiCTS) and [CTSLauncher](https://github.com/chenxiaolong/CTSLauncher). View [all contributors](https://github.com/Rohith-E-S/HyperGesture/graphs/contributors).

## License

Licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See [LICENSE](LICENSE) for details.

Copyright (C) 2026 Henrique Almeida and contributors.
