# HyperGesture

> Edge gestures for Xiaomi HyperOS, so you can keep the launcher you actually like.

HyperOS ties gesture navigation to the stock launcher—switching to Nova, Niagara, or Lawnchair drops you back to three buttons. HyperGesture brings edge gestures back without root, ADB, or a computer on Android 11+.

**[Download the latest release](https://github.com/Rohith-E-S/HyperGesture/releases/latest)**

## Gestures

| Gesture | Does |
| --- | --- |
| Swipe in from the left or right edge | Back |
| Swipe up from the bottom edge | Home |
| Swipe up from the bottom and hold | Recent apps |
| Swipe right or left along the bottom edge | Previous or next app (when app switching is on) |
| Touch and hold the middle of the bottom edge | Circle to Search (when enabled) |

In landscape, the first bottom swipe shows a confirmation pill and a second swipe within 2 seconds goes Home. Distances and delays are configurable in **Gesture settings**.

Use the **Use gestures** switch on Home—or the **HyperGesture** Control Center tile—to pause gestures and bring back the navigation buttons. If a banking or payment app blocks payments due to an active accessibility service, tap the Control Center tile before paying; with Shizuku enabled, it also disables the accessibility service and re-enables both on the next tap.

## Install

1. Install `hypergesture.apk` from [the latest release](https://github.com/Rohith-E-S/HyperGesture/releases/latest).
2. Allow restricted settings under **Settings › Apps › HyperGesture › ⋮ › Allow restricted settings**.
3. Enable **HyperGesture** under **Settings › Accessibility**, then open the app and follow the setup checklist.

If HyperOS stops the service after a reboot, allow notifications for a quick **Gestures are off** shortcut, or check **Troubleshooting** in the app.

## Navigation bar recovery (Shizuku)

HyperOS resets gesture mode at boot and on launcher changes. The opt-in **Navigation setting recovery (Shizuku)** switch in Setup keeps the 3-button bar hidden using [Shizuku](https://shizuku.rikka.app/download/) (once Accessibility, Autostart, and Battery setup are complete). On non-rooted devices, Shizuku must be restarted after each reboot.

See [docs/hyperos-navigation.md](docs/hyperos-navigation.md) for platform details and [docs/development.md](docs/development.md) for building and testing.

## Privacy

The accessibility service only watches thin edge strips and withholds window content and accessibility events, so it never reads your screen or keystrokes. The app has no ads or analytics and only connects online for the opt-in GitHub update check.

## Contributors

- Henrique Almeida ([@h3nc4](https://github.com/h3nc4)) — Author, Gestures
- Victor Eduardo ([@victoresidoro](https://github.com/victoresidoro)) — Circle to Search, Control Center tile, edge-to-edge & wrapping labels
- Rohith-E-S ([@Rohith-E-S](https://github.com/Rohith-E-S)) — Shizuku navigation bar recovery, App switch animation

Circle to Search launches like [MiCTS](https://github.com/parallelcc/MiCTS) and [CTSLauncher](https://github.com/chenxiaolong/CTSLauncher). See [all contributors](https://github.com/Rohith-E-S/HyperGesture/graphs/contributors).

## License

GPL-3.0-or-later, see [LICENSE](LICENSE). Copyright (C) 2026 Henrique Almeida and contributors.
