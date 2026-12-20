//! A seek table for previews of immutable, app-owned G-code. The index stores
//! parser checkpoints and compact counts. No source data, paths or file handles
//! survive in it. Only a complete, unchanged scan can publish an index.

use super::{EngineError, TOOLPATH_TOOL_COUNT, ToolpathRole};
use std::fs::Metadata;
use std::sync::Mutex;

const MAX_INDEXED_FILES: usize = 2;
const MAX_CHECKPOINTS: usize = 4096;
// One optional 8-byte summary per navigable layer plus a 640-byte table of
// exact first occurrences. Even million-layer files keep their seek index.
const MAX_ACTIVITY_LAYERS: usize = 65_536;
const GUIDE_SLOTS: usize = ToolpathRole::COUNT * TOOLPATH_TOOL_COUNT;
const TOOL_SWITCH: i32 = 1 << 10;

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) enum LayerMarker {
    Change,
    Numbered,
    DepositedZ,
}

/// Distinct per-object annotations corroborate a layer-height reset. A single
/// model often repeats the very same label on every layer and can emit more
/// than one label format. Compare each format separately; retain no names.
#[derive(Default)]
pub(super) struct ObjectEvidence {
    first_hashes: [Option<u64>; 3],
}

impl ObjectEvidence {
    pub fn distinct(&mut self, format: usize, name: &str) -> bool {
        use std::hash::{DefaultHasher, Hash, Hasher};
        let mut hash = DefaultHasher::new();
        name.hash(&mut hash);
        let id = hash.finish();
        *self.first_hashes[format].get_or_insert(id) != id
    }
}

/// Nominal heights follow execution order. A sequential job can return to the
/// first layer of the next object. Defer validation to EOF because some slicers
/// place the object-order setting in a configuration block after all motions.
pub(super) struct Heights {
    pub current: Option<f32>,
    previous: Option<f32>,
    pub reset: bool,
    pub min: f32,
    pub max: f32,
    pub values: Vec<f32>,
}

impl Heights {
    pub fn new() -> Self {
        Self {
            current: None,
            previous: None,
            reset: false,
            min: f32::INFINITY,
            max: f32::NEG_INFINITY,
            values: Vec::new(),
        }
    }

    pub fn complete(&mut self, selected: bool) -> Result<(), EngineError> {
        let z = self.current.take().ok_or_else(|| {
            EngineError::Parse("G-code preview is missing layer heights".to_owned())
        })?;
        self.reset |= self.previous.is_some_and(|previous| z <= previous);
        self.previous = Some(z);
        if selected {
            self.values.push(z);
            self.min = self.min.min(z);
            self.max = self.max.max(z);
        }
        Ok(())
    }
}

#[derive(Clone, Copy)]
pub(super) struct MotionState {
    pub line_number: u32,
    pub x: f32,
    pub y: f32,
    pub z: Option<f32>,
    pub x_origin: f32,
    pub y_origin: f32,
    pub z_origin: f32,
    pub e: f32,
    pub relative_positioning: bool,
    pub relative_extrusion: bool,
    pub unit_scale: f32,
    pub xy_plane: bool,
    pub absolute_arc_center: bool,
    pub linear_feed: bool,
    pub feed: Option<f32>,
    pub known_xy: u8,
    pub role: ToolpathRole,
    pub tool: usize,
    pub marker: Option<LayerMarker>,
}

impl Default for MotionState {
    fn default() -> Self {
        Self {
            line_number: 0,
            x: 0.0,
            y: 0.0,
            z: None,
            x_origin: 0.0,
            y_origin: 0.0,
            z_origin: 0.0,
            e: 0.0,
            relative_positioning: false,
            relative_extrusion: false,
            unit_scale: 1.0,
            xy_plane: true,
            absolute_arc_center: false,
            linear_feed: true,
            feed: None,
            known_xy: 0,
            role: ToolpathRole::Other,
            tool: 0,
            marker: None,
        }
    }
}

#[derive(Clone, Copy)]
pub(super) struct Checkpoint {
    pub offset: u64,
    pub layer: usize,
    pub state: MotionState,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub(super) struct FileIdentity {
    device: u64,
    inode: u64,
    size: u64,
    modified: (i64, i64),
    changed: (i64, i64),
}

#[cfg(unix)]
pub(super) fn identity(metadata: &Metadata) -> Option<FileIdentity> {
    use std::os::unix::fs::MetadataExt;
    Some(FileIdentity {
        device: metadata.dev(),
        inode: metadata.ino(),
        size: metadata.len(),
        modified: (metadata.mtime(), metadata.mtime_nsec()),
        changed: (metadata.ctime(), metadata.ctime_nsec()),
    })
}

// No inode/change-time guarantee: fall back to streaming the source.
#[cfg(not(unix))]
pub(super) fn identity(_: &Metadata) -> Option<FileIdentity> {
    None
}

static RECENT: Mutex<Vec<(FileIdentity, LayerIndex)>> = Mutex::new(Vec::new());

// A single set of extrema for the document, never an array per movement.
// Only depositing paths after layer detection contribute. Home, start,
// retract, end parking and lift commands must not inflate the estimates.
#[derive(Default)]
struct MotionSummary {
    extrema: [Option<(f32, i32)>; 7],
}

impl MotionSummary {
    fn update(&mut self, index: usize, value: f32, layer: usize) {
        let entry = &mut self.extrema[index];
        if value.is_finite()
            && entry.is_none_or(|(old, _)| match index {
                0 | 2 | 4 => value < old,
                _ => value > old,
            })
        {
            *entry = Some((value, layer as i32));
        }
    }

    fn pack(&self, out: &mut Vec<i32>) {
        for pair in self.extrema {
            let (value, layer) = pair.unwrap_or((0.0, -1));
            out.extend([value.to_bits() as i32, layer]);
        }
    }
}

pub(super) struct LayerIndex {
    stride: usize,
    entries: Vec<Checkpoint>,
    layers: usize,
    activity: Vec<[i32; 2]>,
    first_use: [i32; GUIDE_SLOTS],
    last_tool: Option<usize>,
    summary: MotionSummary,
}

impl LayerIndex {
    pub fn new() -> Self {
        Self {
            stride: 1,
            entries: Vec::new(),
            layers: 0,
            activity: Vec::new(),
            first_use: [-1; GUIDE_SLOTS],
            last_tool: None,
            summary: MotionSummary::default(),
        }
    }

    // The first 4096 layers have exact per-layer seeks. For extreme jobs,
    // halve the table on growth so even a million layers use 4096 slots.
    pub fn record(&mut self, layer: usize, offset: u64, state: MotionState) {
        self.layers = layer + 1;
        if layer < MAX_ACTIVITY_LAYERS {
            self.activity.push([0, 0]);
        } else if layer == MAX_ACTIVITY_LAYERS {
            self.activity = Vec::new();
        }
        if !layer.is_multiple_of(self.stride) {
            return;
        }
        if self.entries.len() == MAX_CHECKPOINTS {
            self.stride *= 2;
            self.entries
                .retain(|entry| entry.layer.is_multiple_of(self.stride));
        }
        self.entries.push(Checkpoint {
            offset,
            layer,
            state,
        });
    }

    // Count G-code moves before resampling. A circular command counts once,
    // a stationary unretract does not count, and travel cannot switch tools.
    pub fn deposit(&mut self, layer: usize, motion: &MotionState, start_z: Option<f32>) {
        let role = motion.role;
        let tool = motion.tool;
        if let Some([count, features]) = self.activity.get_mut(layer) {
            *count = count.saturating_add(1);
            *features |= (1 << (role as usize)) | (1 << (16 + tool));
            if self.last_tool.is_some_and(|previous| previous != tool) {
                *features |= TOOL_SWITCH;
            }
            self.last_tool = Some(tool);
            let first = &mut self.first_use[role as usize * TOOLPATH_TOOL_COUNT + tool];
            if *first < 0 {
                *first = layer as i32;
            }
            if let Some(z) = motion.z {
                self.summary.update(4, z.min(start_z.unwrap_or(z)), layer);
                self.summary.update(5, z.max(start_z.unwrap_or(z)), layer);
            }
            if let Some(feed) = motion.feed {
                self.summary.update(6, feed, layer);
            }
        }
    }

    pub fn include_xy(&mut self, layer: usize, [x, y]: [f32; 2]) {
        self.summary.update(0, x, layer);
        self.summary.update(1, x, layer);
        self.summary.update(2, y, layer);
        self.summary.update(3, y, layer);
    }

    // Contract with LayerActivity.kt. This small side channel leaves the
    // existing direct geometry buffer format unchanged. Never rescan on miss.
    pub fn activity(identity: Option<FileIdentity>) -> Option<Vec<i32>> {
        let source = identity?;
        let recent = RECENT.lock().ok()?;
        let (_, index) = recent.iter().find(|pair| pair.0 == source)?;
        if index.activity.is_empty() || index.activity.len() != index.layers {
            return None;
        }
        let mut result = Vec::with_capacity(index.layers * 2 + GUIDE_SLOTS + 14);
        result.extend_from_slice(index.activity.as_flattened());
        result.extend_from_slice(&index.first_use);
        index.summary.pack(&mut result);
        Some(result)
    }

    pub fn seek(&self, first: usize) -> Option<(usize, Checkpoint)> {
        let layer = first.min(self.layers.checked_sub(1)?);
        self.entries
            .get(layer / self.stride)
            .copied()
            .map(|point| (self.layers, point))
    }

    pub fn lookup(identity: Option<FileIdentity>, first: usize) -> Option<(usize, Checkpoint)> {
        let source = identity?;
        let mut recent = RECENT.lock().ok()?;
        let index = recent.iter().position(|entry| entry.0 == source)?;
        let entry = recent.remove(index);
        let result = entry.1.seek(first);
        recent.push(entry);
        result
    }

    pub fn publish(self, identity: Option<FileIdentity>) {
        if let Some(source) = identity
            && let Ok(mut recent) = RECENT.lock()
        {
            recent.retain(|entry| entry.0 != source);
            if recent.len() >= MAX_INDEXED_FILES {
                recent.remove(0);
            }
            recent.push((source, self));
        }
    }
}
