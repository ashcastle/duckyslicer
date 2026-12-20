# Native slicer runtime

DuckySlicer does not link a prebuilt slicer engine. The Android ARM64 runtime is
built from pinned third-party source during the Gradle build, and every input is
locked in a single file:

- `native/slicer-runtime/versions.env` — repository URLs, commits, archives, and
  SHA-256 digests for the runtime, the engine, and all native dependencies.
- `native/slicer-runtime/build.sh` — the authoritative, ordered build procedure.
- `third_party/android-slicer-runtime` — git submodule at the exact runtime commit
  recorded in `versions.env`.
- `tools/verify_native_safety.py` — policy check that the pins and the JNI failure
  containment stay intact.

## Lineage and licensing

| Component | Source | License |
| --- | --- | --- |
| Android runtime / JNI bridge | `taylormadearmy/u1-slicer-for-android` | AGPL-3.0 |
| Slicer engine | `taylormadearmy/OrcaSlicer` | AGPL-3.0 |

Both are community forks of AGPL projects (PrusaSlicer / SoftFever OrcaSlicer).
Attribution and the exact revisions are recorded in `THIRD_PARTY_NOTICES.md`.
Generated profile catalogs are derived from the pinned engine tree and stay under
the same AGPL terms.

## Patch stack

Changes never edit the upstream forks in place. They live as reviewable patches
applied to a scratch worktree, with two distinct layers:

1. **Runtime bridge patches** — applied to the runtime fork worktree, in order,
   starting with `runtime.patch` (the Android adaptation). `build.sh` lists the
   full order; the current stack is `runtime.patch`, `project-3mf.patch`,
   `profile-options.patch`, … through `auto-line-width.patch` (27 patches total).
2. **Engine patches** — the ten `engine-*.patch` files, applied to the nested
   `app/src/main/cpp/orcaslicer` engine subtree (`engine-profile-options.patch`
   through `engine-first-layer-duration.patch`). The first-layer duration uses
   the normal or silent layer time, excluding the startup moves charged to layer 1.

Each patch is guarded by `git apply --check` before `git apply`; a patch that no
longer applies fails the build with a specific diagnostic instead of producing a
silently different binary. Because the worktree is reused across builds, the
script first reverses every patch that is already present to normalize the tree,
then re-applies the whole stack forward.

`native/slicer-runtime/overlay/` holds a few files that are copied wholesale
instead of patched (for example the `sapil_*` sources and two stub headers used by
the Android build).

### Adding or changing a patch

1. Make the change in a scratch checkout of the runtime/engine at the pinned
   commit.
2. Export a focused patch into `native/slicer-runtime/` and register it in
   `build.sh` in the correct position (engine patches go in the `engine_patches`
   array).
3. Keep the existing guard/`die` pair so an unreviewed tree cannot build.
4. Rebuild and re-run the qualification corpus plus the desktop comparison before
   merging. Do not move a pin or reorder patches without that evidence.

## Reproducibility risk

The runtime and engine commits point at single-maintainer community forks. If
those repositories are deleted, made private, or force-pushed, the pinned commits
can become unreachable and a clean build stops being reproducible.

Mitigations already in place:

- `tools/generate_source_bundle.py` can produce a recursive source archive and
  a manifest recording runtime and engine gitlinks and external inputs. Do not
  assume a source archive is embedded in every APK or uploaded with every release.
- The APK-only release records the source tag, APK SHA-256, and signing certificate
  SHA-256 in its release notes. Local diagnostic outputs are retained separately.
- Native dependency sources and outputs are cached by their locked inputs, so an
  unchanged pin does not re-fetch on every run.

Recommended follow-up for maintainers: mirror the two fork repositories (or their
pinned trees) to an organization-owned location and record that mirror in
`THIRD_PARTY_NOTICES.md`, so the exact build inputs have an independent backup.

## Build cost

`tools/prepare_slicer_runtime.py` records a persistent engine fingerprint outside
the Android app build directory. The fingerprint covers every native patch,
overlay, the builder, locked versions, submodule revisions, and NDK version.
Kotlin/UI changes reuse that engine; changed native inputs rebuild it. Missing or
corrupt cache metadata never silently adopts an unverified binary. Edits to the
upstream checkouts must first be exported to the reviewed patch stack.

Debug builds stage a `--strip-debug` copy from
`build/native-slicer/light/arm64-v8a/`. This keeps the native symbol table and JNI
exports while avoiding copies of the full DWARF information through Gradle's
debug intermediates. Release builds still stage the full engine and retain
`ndk.debugSymbolLevel = "FULL"` for release crash diagnostics. Rust, the shared
C++ runtime, and each engine variant have separate staging directories.

Full engines are retained by Build ID in
`build/native-slicer/symbols/<build-id>/arm64-v8a/`. The current output is a hard
link to its archive, so this retention does not duplicate the large file. A
rebuild detaches the current link first and preserves older symbol archives.
Do not discard these archives while their matching builds remain in use.

The first build without a verified cache compiles the engine. A legacy output
can be migrated once with `--import-release <LOCAL-RELEASE.json>`: this verifies
the recorded APK checksum, the engine inputs at its source commit, and a
byte-for-byte match between the stripped engine and the APK library.

The cache also retains the observed vendored native dependency inventory, bound
to the engine fingerprint and checksum. Cold engine builds collect this from
Ninja; a verified legacy import recovers the reviewed inventory from that same
release APK. Offline notices still check this inventory against the current
license policy, without keeping C++ object files solely to regenerate notices.

CI additionally bounds compilation caching with a content-addressed `ccache`
and a native dependency cache. Android `clean` or loss of Gradle task history
does not remove the persistent verified engine cache.

## Experimental non-planar top finishing

The Android worker projects the transformed binary STL onto a 0.2 mm XY grid
and uses its highest intersections. This is an independent implementation
inspired by the desktop [ContourZ](../src/libslic3r/ContourZ.cpp) and the
height-field approach in [Unlayered Slicer](https://github.com/Unlayered3D/Unlayered-Slicer/blob/0eb63cfa46c84bd01143cb78c9557384b6a6dff7/src/libslic3r/NonplanarTop.hpp).
[PancakeSlicer](https://github.com/ZimengXiong/PancakeSlicer) was reviewed
for its curved-surface techniques. No third-party binaries or code from those
two forks are bundled.

Only newly sliced linear top-surface strokes with absolute XYZ and relative E
qualify. Walls, travels and the first layer retain the native path. The worker
samples eligible shallow slopes (gradient up to 0.20) at most 0.25 mm apart,
lowers the nozzle by at most 0.08 mm, 35% of the layer height or 18% of the
nozzle diameter, whichever is smallest, and respects minimum layer height.
The extrusion scales with the mean local gap. Each stroke ends at its original
XYZ and feed. Time and filament estimates remain the native estimates.

The footprint check requires a continuous patch around each sample extending
by at least 0.2 mm or 0.75 nozzle diameters on either side. Projected steep
edges also disqualify a patch. Bidirectional slope limiting and smoothing
bound the commanded Z change to 0.12 mm per mm of XY before rounding.
The feed cap reserves 20% of the configured vertical speed. Fractional
extrusion rounding is carried forward within a stroke. These checks do
not establish clearance for the heater block, fan duct or a second tool.

The worker records the number of original strokes it replaced, the largest
downward correction in micrometres, and the last layer with that correction.
The preview can open that layer directly without rescanning every path to
find a corrected section. The result carries these values through process
recovery only when the rewritten file was successfully installed.

Use a single volume and filament. Rafts, ironing, spiral mode, layer events,
unsupported motion modes, excessive geometry or G-code above 64 MiB keep
the original artifact. A candidate is published only after complete processing.
The opt-in stays out of portable archives. There is no full toolhead collision
simulation. Check nozzle and toolhead clearance before testing a print.

## Print volume checks

The Rust transform collects machine-space bounds as it writes printable STL
vertices. Modifier volumes do not enlarge those bounds. Slicing rejects a
model entirely below the bed, beyond the rectangular XY limits or above the
configured height. The check leaves detailed bed polygons, exclusion zones
and toolpath generation to the slicer. It does not restrict model exports
or prevent arranging an object that starts outside the bed.

## Bounded surface preview

The preview accumulates samples of actual exterior extrusions before line
simplification. An optional tail in the version 4 direct buffer follows the
path end offsets. It contains the voxel pitch and up to 40,000 records of
XYZ, role, tool and shading. A single layer uses the path stream alone.
The renderer can drop the entire optional surface when the sampling budget
is exhausted. It never synthesizes an exterior from the source STL. The
overview is approximate and can hide small gaps. Inspect individual layers
when checking infill, thin features and contact with the plate.

### Section navigation and source moves

The native reader indexes two recent immutable inputs with at most 4,096
parser checkpoints per file. Each checkpoint includes the active coordinate
and extrusion modes, origin, tool, feature, feed and physical line number.
Larger layer counts reduce the index density. A cold read validates the file
before publishing the index. A layer seek resumes from the preceding checkpoint.
Per-layer motion counts and feature/tool masks cover up to 65,536 layers.
They count depositing commands before any line reduction or arc tessellation.

Opening the separate move view reads a page of up to 16,384 source motions on
one layer. Each 16-word record includes a byte offset into the private source.
A bounded read fetches a clipped command excerpt after selection settles.
The top view batches up to 65,536 line segments per page. Arcs remain a
single selectable command. Geometry and shortcuts are local to the page.
Inferred layers in unmarked files follow depositing Z changes, so continuous
spirals and arbitrary machine macros cannot be interpreted reliably.
