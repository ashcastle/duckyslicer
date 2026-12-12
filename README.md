<p align="center">
  <img src="docs/assets/duckyslicer-mark.svg" alt="DuckySlicer duck mark" width="128">
</p>

<h1 align="center">DuckySlicer</h1>

<p align="center">
  <strong>Slice on Android, on-device and offline.</strong>
</p>

<p align="center">
  <img alt="Android 8+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&amp;logoColor=white">
  <img alt="ARM64" src="https://img.shields.io/badge/APK-arm64--v8a-F6C945">
  <img alt="Offline first" src="https://img.shields.io/badge/workflow-offline--first-202124">
  <img alt="License AGPL-3.0" src="https://img.shields.io/badge/license-AGPL--3.0-blue">
</p>

DuckySlicer is an offline Android slicer for importing models, preparing print
jobs, previewing layers, and exporting G-code directly on your device.

> DuckySlicer is an alpha project under active development. If you want to follow
> the project, a ⭐ on the repository helps others find it.

## Features

- On-device slicing with a lightweight G-code surface overview and single-layer inspection
- Experimental non-planar finishing on shallow top surfaces
- Printer, filament, and slicing profiles
- Multi-object projects, automatic arrangement, and support painting
- Touch-first phone and tablet interface
- Optional OctoPrint and Klipper/Moonraker connections with read-only printer setup
- 22 app languages, with English as the default

## Printer support

Bundled printer, filament, and process profiles are normalized from the pinned
OrcaSlicer profile catalog. The out-of-the-box printer defaults target the
Snapmaker U1 family (0.2/0.4/0.6/0.8 mm nozzles) plus a generic Cartesian
printer, with Generic PLA as the initial filament; other printers are selected from the bundled catalog or added by
importing an OrcaSlicer profile bundle. This is an ARM64, Android 8+ build, so
only `arm64-v8a` devices are supported.

From a saved connection in **Printer**, read the printer settings, check the
proposed dimensions and apply them to the active project. Setup supports
rectangular single-extruder printers. OctoPrint supplies the current profile,
including its origin. Choose the firmware explicitly. Klipper axis limits can
include parking travel, so verify the usable size and the lower-left origin.
Check temperatures, motion limits and start/end scripts before printing.
The setup request never writes to the printer or imports macros.

## Inspecting a slice

**3D** shows an approximation from extruded G-code, including a bounded
surface for large models. **First** and **Section** load a single layer for
closer inspection. The slider reloads on release. Use the expanded panel to
filter paths by feature or filament and inspect a layer range.

For experimental top finishing, select one model, open **… → Variable layer
height** and enable **Non-planar tops**. The setting stays in the local draft.
Supported strokes are marked in the G-code and the suggested file name starts
with `NP-`. The preview shows the corrected path count and maximum height
change. Tap the layer number next to the correction to inspect that cross
section, then tap again to return to 3D. The editor flags incompatible
settings and the preview reports when the original paths were kept. See the
[runtime notes](docs/NATIVE_RUNTIME.md#experimental-non-planar-top-finishing)
for limits and clearance considerations.

When previewing an imported G-code file, use **Close G-code** to return to
the project before exporting or sending a project slice. An empty layer and
paths hidden by display filters have separate messages.

## Install

Download the signed ARM64 APK from [GitHub Releases](https://github.com/ashcastle/duckyslicer/releases).
Android may ask you to allow installation from the browser or file manager used to
open the APK.

## Build

Requirements: the latest security update of JDK 17 (OpenJDK 17.0.21.0.2 or
Corretto 17.0.21.0.10 or newer, including the CVE-2026-91403 fix),
Android SDK 36, Android NDK 28.2, Rust, `cargo-ndk`, CMake, Ninja, and Git.

```shell
git submodule update --init --recursive
cd android
./gradlew --dependency-verification=strict assembleDebug
```

The debug APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`.

## License

DuckySlicer is distributed under the [GNU Affero General Public License v3](LICENSE.txt).
See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for third-party notices.
