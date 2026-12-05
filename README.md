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

<br>In landscape, the first bottom swipe shows a confirmation pill and a second swipe within 2 seconds goes Home. Distances and delays are configurable in **Gesture settings**.

Use the **Use gestures** toggle on Home—or the **HyperGesture** Control Center tile—to pause gestures and bring back the navigation buttons. 

**If a banking or payment app blocks payments due to an active accessibility service, tap the Control Center tile before opening such apps; with Shizuku enabled, it also disables the accessibility service and re-enables both on the next tap.**


## Install & setup

**[Shizuku](https://shizuku.rikka.app/download/) is the recommended way to set up HyperGesture.** Start it once (wireless debugging is enough, no computer needed) and the app enables its own permissions instead of sending you through the system menus: restricted settings, accessibility, and off HyperOS the battery exemption. Shizuku is also what powers the two optional extras—**navigation bar recovery** on HyperOS and the **1-tap accessibility pause** for banking apps.

### Recommended: with Shizuku

1. Install `hypergesture.apk` from [the latest release](https://github.com/Rohith-E-S/HyperGesture/releases/latest) and open HyperGesture.
2. On HyperOS, allow **Autostart** and set **Battery: no restrictions**—HyperOS does not let Shizuku change either of those two. The app does not wait for them: a Shizuku permission granted before you opened it still gets the Accessibility service running.
3. Grant **Use Shizuku** when prompted. HyperGesture then turns on **Allow restricted settings** (Android 13+) and **Accessibility** by itself, plus the battery optimization exemption off HyperOS. The Shizuku row stays open until the service is actually running, so a half-finished run is visible.

### Without Shizuku: manual setup

Tap **Skip** (or **Continue without Shizuku**) and do the same steps by hand:

1. Allow restricted settings under **Settings › Apps › HyperGesture › ⋮ › Allow restricted settings**. The Accessibility switch stays greyed out until you do.
2. Enable **HyperGesture** under **Settings › Accessibility**.
3. Off HyperOS, set **Battery: no restrictions** in App info.

Either way, add the **HyperGesture** Control Center tile and, on HyperOS, leave **Navigation setting recovery (Shizuku)** on if you want the 3-button bar to stay hidden.

If HyperOS stops the service after a reboot, allow notifications for a quick **Gestures are off** shortcut, or check **Troubleshooting** in the app.


## Navigation bar recovery (Shizuku)

HyperOS resets gesture mode at boot and on launcher changes. The opt-in **Navigation setting recovery (Shizuku)** switch in Setup keeps the 3-button bar hidden using [Shizuku](https://shizuku.rikka.app/download/) (once Accessibility, Autostart, and Battery setup are complete). On non-rooted devices, Shizuku must be restarted after each reboot.


## Privacy

The accessibility service only watches thin edge strips and withholds window content and accessibility events, so it never reads your screen or keystrokes. The app has no ads or analytics and only connects online for the opt-in GitHub update check. Navigation recovery (opt-in, via Shizuku) may also change the device-wide phantom-process monitor setting whilst navigation recovery is on, so Shizuku's server is not reaped while the screen is off; turning navigation recovery off puts the system defaults back (best effort, via the same Shizuku shell).


## Contributors

- Rohith-E-S ([@Rohith-E-S](https://github.com/Rohith-E-S)) — Shizuku integration, App switch animation, Control Center tile.
- Henrique Almeida ([@h3nc4](https://github.com/h3nc4)) — Gestures
- Victor Eduardo ([@victoresidoro](https://github.com/victoresidoro)) — Circle to Search, edge-to-edge & wrapping labels

Circle to Search launches like [MiCTS](https://github.com/parallelcc/MiCTS) and [CTSLauncher](https://github.com/chenxiaolong/CTSLauncher). See [all contributors](https://github.com/Rohith-E-S/HyperGesture/graphs/contributors).

## License

GPL-3.0-or-later, see [LICENSE](LICENSE). Copyright (C) 2026 Henrique Almeida and contributors.
