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

- On-device slicing with a bounded 3D overview, layer playback and individual move inspection
- Experimental non-planar finishing on shallow top surfaces
- Printer, filament, and slicing profiles
- Multi-plate comparisons, model checks, orientation suggestions, batch copies and support painting
- Korean and English print advice with an optional local Qwen3 model and DuckySlicer LoRA
- Touch-first phone and tablet interface
- Optional OctoPrint and Klipper/Moonraker connections with read-only printer setup
- 22 app languages, with English as the default

See the [mobile workflow review in Korean](docs/MOBILE_SLICING_REVIEW.ko.md)
for the changes in this checkout, sample measurements and scope of the comparisons.
New workflow controls include English and Korean text. Other locales fall back to English for these controls.

## Print advisor

Open **AI** in the slicing panel. The first tap offers a separate 397 MB model
download from Hugging Face, installation from a matching local file, or a
manual symptom list. The download can be paused and resumed. A project and
its print settings are never sent to a model server.

Describe one symptom in Korean or English. The on-device model ranks 23 print
issues plus an unknown category. Review the check, adjust a proposed value
and try it on a copy of your plate. Applying a setting requires an explicit
tap. Open AI settings to remove the downloaded model.

See the [Korean guide](docs/ADVISOR.ko.md) and [local training procedure](tools/advisor/README.md)
for provenance, accuracy on authored examples and limits.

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
The add-printer sheet can discover advertised Moonraker and OctoPrint services
on the local network on request. Selecting a result only fills in the address.
Review the endpoint before entering a key. Manual entry remains available.

## Preparing a plate

Open **Setup** to choose a print intent and review the changed values.
Try a different process on a duplicate plate to compare time and material after
slicing. The plate list separates pending jobs from plates with results.

From the placement check, tap a model footprint and choose **Check model**.
For parts with at most 262,144 triangles, this reads the original mesh. Open
edges and ambiguous shells need review. A cleanup copies the plate, preserving
the original geometry and its settings. It is available only for unpainted,
single-part objects with a single unambiguous closed shell after removing
redundant triangles. It does not fill holes or test for self-intersections.

## Inspecting a slice

**3D** shows an approximation from extruded G-code, including a bounded
surface for large models. **First** and **Section** load a single layer for
closer inspection. The slider reloads on release. Use the expanded panel to
filter paths by feature or filament and inspect a layer range.

Tap the layer count to jump by number or height, find an empty layer, or select
**Step through moves**. Tap a line to see its source command, endpoints,
extrusion change and commanded feed. Use the arrows to include Z moves and
extruder-only commands. The separate move view shows the original sequence
across all tools, including moves hidden in the 3D view. The speed display
does not simulate firmware acceleration, macros or machine limits.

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
Android SDK 36, Android NDK 28.2, Rust, `cargo-ndk`, CMake, Ninja, Python 3,
curl, tar and Git. The first build fetches checksum-pinned llama.cpp sources.
The adapter ships with the app. Building does not require MLX or a base model.

```shell
git submodule update --init --recursive
cd android
./gradlew --dependency-verification=strict assembleDebug
```

The debug APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`.

## License

DuckySlicer is distributed under the [GNU Affero General Public License v3](LICENSE.txt).
See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for third-party notices.
