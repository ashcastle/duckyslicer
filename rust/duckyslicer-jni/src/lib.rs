#![deny(unsafe_op_in_unsafe_fn)]

mod facet_fill;
mod mesh_audit;
mod preview_seek;
mod preview_trace;

use preview_seek::{Checkpoint, LayerIndex, LayerMarker, MotionState};
use std::cmp::Ordering as CmpOrdering;
use std::collections::{BinaryHeap, HashMap, HashSet};
use std::ffi::c_char;
use std::fs::{File, OpenOptions};
use std::io::{BufRead, BufReader, BufWriter, Read, Seek, SeekFrom, Write};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};

use jni::errors::LogErrorAndDefault;
use jni::objects::{JByteBuffer, JClass, JFloatArray, JIntArray, JString};
use jni::sys::{jboolean, jfloat, jfloatArray, jint, jintArray, jstring};
use jni::{Env, EnvUnowned};
use serde::{Deserialize, Serialize};
use thiserror::Error;

unsafe extern "C" {
    fn duckyslicer_core_version(output: *mut c_char, capacity: usize) -> usize;
    fn duckyslicer_probe_vulkan(capabilities: *mut VulkanCapabilitiesNative);
}

const CORE_VERSION_BUFFER_BYTES: usize = 128;

#[repr(C)]
struct VulkanCapabilitiesNative {
    loader_api_version: u32,
    physical_device_count: u32,
    device_api_version: u32,
    driver_version: u32,
    vendor_id: u32,
    device_id: u32,
    device_type: u32,
    compute_queue_family: u32,
    api_available: u8,
    compute_queue_available: u8,
    shader_int64: u8,
    software_device: u8,
    driver_probe_passed: u8,
    auto_candidate: u8,
    device_name: [c_char; 256],
    reason: [c_char; 128],
}

impl Default for VulkanCapabilitiesNative {
    fn default() -> Self {
        Self {
            loader_api_version: 0,
            physical_device_count: 0,
            device_api_version: 0,
            driver_version: 0,
            vendor_id: 0,
            device_id: 0,
            device_type: 0,
            compute_queue_family: u32::MAX,
            api_available: 0,
            compute_queue_available: 0,
            shader_int64: 0,
            software_device: 0,
            driver_probe_passed: 0,
            auto_candidate: 0,
            device_name: [0; 256],
            reason: [0; 128],
        }
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct VulkanCapabilities {
    api_available: bool,
    loader_api_version: String,
    physical_device_count: u32,
    device_name: String,
    device_api_version: String,
    driver_version: u32,
    vendor_id: u32,
    device_id: u32,
    device_type: String,
    compute_queue_available: bool,
    compute_queue_family: Option<u32>,
    shader_int64: bool,
    software_device: bool,
    driver_probe_passed: bool,
    auto_candidate: bool,
    auto_enabled: bool,
    reason: String,
}

fn vulkan_version(value: u32) -> String {
    format!(
        "{}.{}.{}",
        value >> 22,
        (value >> 12) & 0x3ff,
        value & 0xfff,
    )
}

fn native_text(value: &[c_char]) -> String {
    let end = value
        .iter()
        .position(|character| *character == 0)
        .unwrap_or(value.len());
    let bytes = value[..end]
        .iter()
        .map(|character| *character as u8)
        .collect::<Vec<_>>();
    String::from_utf8_lossy(&bytes).into_owned()
}

fn core_version_text() -> String {
    let mut buffer = [0 as c_char; CORE_VERSION_BUFFER_BYTES];
    // SAFETY: the C bridge receives a writable fixed buffer and its exact capacity. Its contract
    // writes at most `capacity - 1` bytes plus one terminator and returns the full source length.
    let required = unsafe { duckyslicer_core_version(buffer.as_mut_ptr(), buffer.len()) };
    if required >= buffer.len() {
        return "DuckySlicer native bridge".to_owned();
    }
    native_text(&buffer)
}

fn probe_vulkan() -> VulkanCapabilities {
    let mut native = VulkanCapabilitiesNative::default();
    // SAFETY: the C bridge receives one valid, writable, repr(C) output object and promises to
    // initialize only fields within that object. Fixed-size text fields are bounded again by
    // `native_text`, so a missing terminator cannot turn into an out-of-bounds Rust read.
    unsafe { duckyslicer_probe_vulkan(&mut native) };
    VulkanCapabilities {
        api_available: native.api_available != 0,
        loader_api_version: vulkan_version(native.loader_api_version),
        physical_device_count: native.physical_device_count,
        device_name: native_text(&native.device_name),
        device_api_version: vulkan_version(native.device_api_version),
        driver_version: native.driver_version,
        vendor_id: native.vendor_id,
        device_id: native.device_id,
        device_type: match native.device_type {
            1 => "integrated_gpu",
            2 => "discrete_gpu",
            3 => "virtual_gpu",
            4 => "cpu",
            _ => "other",
        }
        .to_owned(),
        compute_queue_available: native.compute_queue_available != 0,
        compute_queue_family: (native.compute_queue_family != u32::MAX)
            .then_some(native.compute_queue_family),
        shader_int64: native.shader_int64 != 0,
        software_device: native.software_device != 0,
        driver_probe_passed: native.driver_probe_passed != 0,
        auto_candidate: native.auto_candidate != 0,
        auto_enabled: false,
        reason: native_text(&native.reason),
    }
}

const MAX_MODEL_IMPORT_BYTES: u64 = 512 * 1024 * 1024;
const MAX_TEXT_LINE_BYTES: usize = 64 * 1024;
const MAX_STL_COORDINATE_ABS_MM: f32 = 1_000_000.0;
const COARSE_PREVIEW_TRIANGLE_LIMIT: usize = 2_000;
const PREVIEW_TRIANGLE_LIMIT: usize = 12_000;
const DETAIL_PREVIEW_TRIANGLE_LIMIT: usize = 48_000;
const COARSE_PREVIEW_CLUSTER_START_RESOLUTION: u16 = 18;
const PREVIEW_CLUSTER_START_RESOLUTION: u16 = 36;
const DETAIL_PREVIEW_CLUSTER_START_RESOLUTION: u16 = 72;
const MODEL_PREVIEW_PAYLOAD_MAGIC: f32 = 17_492.0;
const MODEL_PREVIEW_PAYLOAD_VERSION: f32 = 3.0;
const MODEL_PREVIEW_HEADER_FLOATS: usize = 12;
const MODEL_PREVIEW_MAX_EXACT_INTEGER: usize = 1 << 24;
const MAX_GCODE_COORDINATE_ABS_MM: f32 = 1_000_000.0;
const MAX_PREVIEW_SEGMENTS: usize = 120_000;
const PREVIEW_COMPACTION_THRESHOLD: usize = MAX_PREVIEW_SEGMENTS * 2;
const MAX_PREVIEW_LAYERS: usize = 1_000_000;
const PREVIEW_PAYLOAD_MAGIC: f32 = 17_491.0;
const PREVIEW_PAYLOAD_VERSION: f32 = 4.0;
const PREVIEW_HEADER_FLOATS: usize = 10 + ToolpathRole::COUNT;
const PREVIEW_PATH_FLOATS: usize = 1;
const TOOLPATH_SEGMENT_FLOATS: usize = 7;
const TOOLPATH_TOOL_COUNT: usize = 16;
const MAX_SURFACE_POINTS: usize = 40_000;
const SURFACE_POINT_FLOATS: usize = 6;
const PREVIEW_MAX_PAYLOAD_FLOATS: usize = PREVIEW_HEADER_FLOATS
    + MAX_PREVIEW_LAYERS
    + MAX_PREVIEW_SEGMENTS * (TOOLPATH_SEGMENT_FLOATS + PREVIEW_PATH_FLOATS)
    + 1
    + MAX_SURFACE_POINTS * SURFACE_POINT_FLOATS;
const PACKED_TOOLPATH_FLOATS: usize = 8;
const TOOLPATH_ROLE_COUNT: usize = 10;
const TOOLPATH_Z_OFFSET_MM: f32 = 0.024;
const TOOLPATH_ROLE_COLORS: [[f32; 3]; TOOLPATH_ROLE_COUNT] = [
    [1.0, 0.812, 0.251],
    [0.267, 0.843, 1.0],
    [0.4, 0.545, 1.0],
    [1.0, 0.384, 0.816],
    [0.655, 0.545, 0.98],
    [0.369, 0.902, 0.659],
    [1.0, 0.42, 0.42],
    [1.0, 0.624, 0.263],
    [0.275, 0.396, 0.565],
    [0.0, 0.843, 0.741],
];
const TOOLPATH_ROLE_WIDTHS_MM: [f32; TOOLPATH_ROLE_COUNT] =
    [0.52, 0.46, 0.40, 0.46, 0.42, 0.42, 0.52, 0.48, 0.36, 0.46];
const INTERNAL_ERROR_JSON: &str =
    "{\"ok\":false,\"error\":\"The file could not be processed safely\"}";
static TEMP_OUTPUT_SEQUENCE: AtomicU64 = AtomicU64::new(0);

#[derive(Debug, Error)]
enum EngineError {
    #[error("Unable to open file: {0}")]
    Open(#[from] std::io::Error),
    #[error("Unable to access Android data: {0}")]
    Jni(#[from] jni::errors::Error),
    #[error("Unable to parse STL mesh: {0}")]
    Parse(String),
    #[error("STL contains no vertices")]
    Empty,
}

struct ToolpathPackingRequest<'a> {
    segments: &'a [f32],
    path_starts: &'a [i32],
    path_ends_exclusive: &'a [i32],
    bed_origin_x: f32,
    bed_origin_y: f32,
    min_z_mm: f32,
    max_z_mm: f32,
    opacity: f32,
    depth_contrast: f32,
    filament_colors: &'a [i32],
    color_by_filament: bool,
    reverse_for_early_z: bool,
    render_as_lines: bool,
}

fn packed_toolpath_color(red: f32, green: f32, blue: f32, alpha: f32) -> f32 {
    let channel = |value: f32| (value.clamp(0.0, 1.0) * 255.0).round() as u32;
    f32::from_bits(channel(alpha) << 24 | channel(blue) << 16 | channel(green) << 8 | channel(red))
}

// Deliver complete records directly to the upload destination. At the 120k
// segment limit this avoids a second 3.84 MB buffer and a full-payload copy.
fn write_toolpath_geometry(
    request: ToolpathPackingRequest<'_>,
    mut write: impl FnMut(&[f32; PACKED_TOOLPATH_FLOATS]) -> Result<(), EngineError>,
) -> Result<(), EngineError> {
    if !request
        .segments
        .len()
        .is_multiple_of(TOOLPATH_SEGMENT_FLOATS)
    {
        return Err(EngineError::Parse(
            "Toolpath segment payload is not aligned".to_owned(),
        ));
    }
    let source_segment_count = request.segments.len() / TOOLPATH_SEGMENT_FLOATS;
    if source_segment_count > MAX_PREVIEW_SEGMENTS
        || request.path_starts.len() != request.path_ends_exclusive.len()
        || request.path_starts.len() > MAX_PREVIEW_SEGMENTS
    {
        return Err(EngineError::Parse(
            "Toolpath packing request exceeds its bound".to_owned(),
        ));
    }
    let scalar_values = [
        request.bed_origin_x,
        request.bed_origin_y,
        request.min_z_mm,
        request.max_z_mm,
        request.opacity,
        request.depth_contrast,
    ];
    if scalar_values
        .iter()
        .any(|value| !value.is_finite() || value.abs() > MAX_GCODE_COORDINATE_ABS_MM)
        || request.min_z_mm > request.max_z_mm
        || !(0.0..=1.0).contains(&request.opacity)
        || !(0.0..=1.0).contains(&request.depth_contrast)
    {
        return Err(EngineError::Parse(
            "Toolpath packing parameters are invalid".to_owned(),
        ));
    }

    let mut selected_segment_count = 0usize;
    let mut previous_end = 0usize;
    for (&start, &end) in request
        .path_starts
        .iter()
        .zip(request.path_ends_exclusive.iter())
    {
        let start = usize::try_from(start)
            .map_err(|_| EngineError::Parse("Toolpath path range is invalid".to_owned()))?;
        let end = usize::try_from(end)
            .map_err(|_| EngineError::Parse("Toolpath path range is invalid".to_owned()))?;
        if start < previous_end || start >= end || end > source_segment_count {
            return Err(EngineError::Parse(
                "Toolpath path range is invalid".to_owned(),
            ));
        }
        selected_segment_count = selected_segment_count
            .checked_add(end - start)
            .ok_or_else(|| EngineError::Parse("Toolpath packing size overflow".to_owned()))?;
        previous_end = end;
    }
    if selected_segment_count > MAX_PREVIEW_SEGMENTS {
        return Err(EngineError::Parse(
            "Toolpath packing selection exceeds its bound".to_owned(),
        ));
    }
    let z_span = (request.max_z_mm - request.min_z_mm).max(0.001);
    let mut color_z_bits: Option<u32> = None;
    let mut height_shade_multiplier = 1.0f32;
    if request.color_by_filament && request.filament_colors.len() != TOOLPATH_TOOL_COUNT {
        return Err(EngineError::Parse(
            "Toolpath filament palette is invalid".to_owned(),
        ));
    }
    let mut packed_colors = [0.0f32; TOOLPATH_TOOL_COUNT];
    let mut packed_color_valid = [false; TOOLPATH_TOOL_COUNT];

    let mut pack_segment = |segment_index: usize| -> Result<(), EngineError> {
        let offset = segment_index * TOOLPATH_SEGMENT_FLOATS;
        let source = &request.segments[offset..offset + TOOLPATH_SEGMENT_FLOATS];
        if source[..5]
            .iter()
            .any(|value| !value.is_finite() || value.abs() > MAX_GCODE_COORDINATE_ABS_MM)
        {
            return Err(EngineError::Parse(
                "Toolpath packing coordinate is invalid".to_owned(),
            ));
        }
        let role_value = source[5];
        if !role_value.is_finite() || role_value < 0.0 || role_value.fract() != 0.0 {
            return Err(EngineError::Parse(
                "Toolpath packing role is invalid".to_owned(),
            ));
        }
        let role = role_value as usize;
        if role >= TOOLPATH_ROLE_COUNT {
            return Err(EngineError::Parse(
                "Toolpath packing role is invalid".to_owned(),
            ));
        }
        let tool_value = source[6];
        if !tool_value.is_finite() || tool_value < 0.0 || tool_value.fract() != 0.0 {
            return Err(EngineError::Parse(
                "Toolpath packing tool is invalid".to_owned(),
            ));
        }
        let tool = tool_value as usize;
        if tool >= TOOLPATH_TOOL_COUNT {
            return Err(EngineError::Parse(
                "Toolpath packing tool is invalid".to_owned(),
            ));
        }
        let x1 = source[0] - request.bed_origin_x;
        let y1 = source[1] - request.bed_origin_y;
        let x2 = source[2] - request.bed_origin_x;
        let y2 = source[3] - request.bed_origin_y;
        let z = source[4];
        let dx = x2 - x1;
        let dy = y2 - y1;
        if dx * dx + dy * dy < 0.000_001 {
            return Ok(());
        }
        if color_z_bits != Some(z.to_bits()) {
            color_z_bits = Some(z.to_bits());
            packed_color_valid.fill(false);
            let normalized_height = ((z - request.min_z_mm) / z_span).clamp(0.0, 1.0);
            let shade = request.depth_contrast * (1.0 - normalized_height) * 0.56;
            height_shade_multiplier = 1.0 - shade;
        }
        let color_index = if request.color_by_filament {
            tool
        } else {
            role
        };
        if !packed_color_valid[color_index] {
            let base = if request.color_by_filament {
                let rgb = request.filament_colors[tool] as u32;
                [
                    ((rgb >> 16) & 0xff) as f32 / 255.0,
                    ((rgb >> 8) & 0xff) as f32 / 255.0,
                    (rgb & 0xff) as f32 / 255.0,
                ]
            } else {
                TOOLPATH_ROLE_COLORS[role]
            };
            packed_colors[color_index] = packed_toolpath_color(
                base[0] * height_shade_multiplier,
                base[1] * height_shade_multiplier,
                base[2] * height_shade_multiplier,
                request.opacity,
            );
            packed_color_valid[color_index] = true;
        }
        let color = packed_colors[color_index];
        let render_z = z + TOOLPATH_Z_OFFSET_MM;
        if request.render_as_lines {
            write(&[x1, y1, render_z, color, x2, y2, render_z, color])?;
        } else {
            write(&[
                x1,
                y1,
                render_z,
                x2,
                y2,
                render_z,
                TOOLPATH_ROLE_WIDTHS_MM[role] / 2.0,
                color,
            ])?;
        }
        Ok(())
    };

    if request.reverse_for_early_z {
        for path_index in (0..request.path_starts.len()).rev() {
            let start = request.path_starts[path_index] as usize;
            let end = request.path_ends_exclusive[path_index] as usize;
            for segment_index in (start..end).rev() {
                pack_segment(segment_index)?;
            }
        }
    } else {
        for path_index in 0..request.path_starts.len() {
            let start = request.path_starts[path_index] as usize;
            let end = request.path_ends_exclusive[path_index] as usize;
            for segment_index in start..end {
                pack_segment(segment_index)?;
            }
        }
    }
    Ok(())
}

struct StlInspection {
    triangles: usize,
    min_mm: [f32; 3],
    max_mm: [f32; 3],
    preview_triangles: Vec<[f32; 9]>,
    preview_triangle_indices: Vec<usize>,
    /// Empty when the interaction mesh already contains every retained surface triangle.
    detail_preview_triangles: Vec<[f32; 9]>,
    /// Empty when the interaction mesh is already within the coarse scene budget per volume.
    coarse_preview_triangles: Vec<[f32; 9]>,
}

#[derive(Clone, Copy, Debug, Hash, PartialEq, Eq, PartialOrd, Ord)]
struct PreviewCell {
    x: u16,
    y: u16,
    z: u16,
}

#[derive(Default)]
struct PreviewCellAccumulator {
    sums: [f64; 3],
    samples: u64,
}

struct PreviewClusterTriangle {
    cells: [PreviewCell; 3],
    source_index: usize,
}

struct PreviewClusterResult {
    triangles: Vec<[f32; 9]>,
    source_indices: Vec<usize>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct StlTransform {
    bed_center_mm: [f32; 2],
    offset_mm: [f32; 2],
    #[serde(default)]
    offset_z_mm: f32,
    rotation_deg: [f32; 3],
    scale: f32,
    #[serde(default)]
    scale_axes: Option<[f32; 3]>,
    #[serde(default)]
    mirror: [bool; 3],
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct StlGroupTransformRequest {
    input_paths: Vec<String>,
    output_paths: Vec<String>,
    #[serde(default)]
    bounds_mask: Option<Vec<bool>>,
    transform: StlTransform,
}

impl StlTransform {
    fn scales(&self) -> [f32; 3] {
        self.scale_axes.unwrap_or([self.scale; 3])
    }

    fn maximum_scale(&self) -> f32 {
        self.scales().into_iter().fold(self.scale, f32::max)
    }
}

#[derive(Clone, Copy, Serialize)]
#[serde(rename_all = "camelCase")]
struct StlTransformFrame {
    source_center_mm: [f32; 3],
    transformed_min_z: f32,
    print_bounds: PrintBounds,
}

// Accumulate machine-space bounds while streaming the final STL. Preview meshes
// can omit extreme vertices, and modifiers must not enlarge the printable part.
#[derive(Clone, Copy, Serialize)]
struct PrintBounds {
    min: [f32; 3],
    max: [f32; 3],
}

impl PrintBounds {
    fn empty() -> Self {
        Self {
            min: [f32::INFINITY; 3],
            max: [f32::NEG_INFINITY; 3],
        }
    }

    fn include(&mut self, vertex: [f32; 3]) {
        for (axis, v) in vertex.into_iter().enumerate() {
            self.min[axis] = self.min[axis].min(v);
            self.max[axis] = self.max[axis].max(v);
        }
    }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct StlTransformResponse {
    ok: bool,
    #[serde(flatten)]
    frame: StlTransformFrame,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct LayOnFaceRequest {
    transform: StlTransform,
    triangle: [f32; 9],
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct LayOnFaceResponse {
    ok: bool,
    rotation_deg: [f32; 3],
}

struct GcodeLayerPreview {
    start_layer: usize,
    end_layer: usize,
    layer_count: usize,
    min_z_mm: f32,
    max_z_mm: f32,
    layer_z_values: Vec<f32>,
    segments: Vec<[f32; 7]>,
    paths: Vec<PreviewPathRange>,
    surface: Option<PreviewSurface>,
}

struct PreviewSurface {
    pitch: f32,
    points: Vec<[f32; SURFACE_POINT_FLOATS]>,
}

#[derive(Default)]
struct SurfaceVoxel {
    sum: [f64; 3],
    count: u32,
    role: ToolpathRole,
    tool: usize,
}

impl SurfaceVoxel {
    fn add(&mut self, sum: [f64; 3], count: u32, role: ToolpathRole, tool: usize) {
        for (total, value) in self.sum.iter_mut().zip(sum) {
            *total += value;
        }
        self.count += count;
        // At mixed boundaries prefer the exterior wall over its support or brim.
        if (role as u8, tool) < (self.role as u8, self.tool) || self.count == count {
            self.role = role;
            self.tool = tool;
        }
    }

    fn center(&self) -> [f32; 3] {
        self.sum.map(|v| (v / self.count as f64) as f32)
    }
}

struct SurfaceGrid {
    pitch: f32,
    voxels: HashMap<[i32; 3], SurfaceVoxel>,
    samples_left: usize,
}

impl SurfaceGrid {
    fn new() -> Self {
        Self {
            pitch: 0.35,
            voxels: HashMap::new(),
            samples_left: 4_000_000,
        }
    }

    // A pathological extent or excessive work drops the entire optional surface,
    // never a misleading partial shell. The line preview remains available.
    fn sample(&mut self, segment: [f32; 7], role: ToolpathRole, tool: usize) -> bool {
        if matches!(
            role,
            ToolpathRole::Infill
                | ToolpathRole::InnerWall
                | ToolpathRole::InternalSolid
                | ToolpathRole::Other
        ) {
            return true;
        }
        let [x, y, end_x, end_y, z, _, _] = segment;
        let dx = end_x - x;
        let dy = end_y - y;
        let length = (dx * dx + dy * dy).sqrt();
        if !length.is_finite() || length > 4096.0 {
            return false;
        }
        let steps = ((length / (0.55 * self.pitch)).ceil() as usize).max(1);
        if steps > self.samples_left {
            return false;
        }
        self.samples_left -= steps;
        for i in 0..steps {
            let t = (i as f32 + 0.5) / steps as f32;
            let sample = [x + dx * t, y + dy * t, z];
            let key = sample.map(|v| (v / self.pitch).floor() as i32);
            self.voxels
                .entry(key)
                .or_default()
                .add(sample.map(f64::from), 1, role, tool);
            if self.voxels.len() > MAX_SURFACE_POINTS {
                if self.pitch >= 11.2 {
                    return false;
                }
                self.pitch *= 2.0;
                let mut merged = HashMap::<_, SurfaceVoxel>::with_capacity(MAX_SURFACE_POINTS / 2);
                for (old_key, cell) in self.voxels.drain() {
                    let parent = old_key.map(|v| v.div_euclid(2));
                    merged
                        .entry(parent)
                        .or_default()
                        .add(cell.sum, cell.count, cell.role, cell.tool);
                }
                self.voxels = merged;
            }
        }
        true
    }

    fn finish(self) -> Option<PreviewSurface> {
        if self.voxels.len() < 256 {
            return None;
        }
        let mut keys: Vec<_> = self.voxels.keys().copied().collect();
        keys.sort_unstable();
        let mut center = [0.0f64; 3];
        for key in &keys {
            for (sum, v) in center.iter_mut().zip(self.voxels[key].center()) {
                *sum += v as f64;
            }
        }
        let center = center.map(|v| (v / keys.len() as f64) as f32);
        let mut points = Vec::with_capacity(keys.len());
        for key in keys {
            let cell = &self.voxels[&key];
            let [x, y, z] = cell.center();
            // Planar skin normals are known. A local fit can mix in bridges
            // underneath a short part and make a flat top appear perforated.
            // Preserve the height of each sample, including shallow Z changes.
            let light = match cell.role {
                ToolpathRole::TopSurface | ToolpathRole::Adhesion => 1.073,
                ToolpathRole::BottomSurface => 0.527,
                _ => self.light(
                    key,
                    [x, y, z],
                    [x - center[0], y - center[1], z - center[2]],
                ),
            };
            points.push([x, y, z, cell.role.code(), cell.tool as f32, light]);
        }
        Some(PreviewSurface {
            pitch: self.pitch,
            points,
        })
    }

    fn light(&self, [i, j, k]: [i32; 3], [x, y, z]: [f32; 3], outward: [f32; 3]) -> f32 {
        // Fit a tangent plane from adjacent sample centers. The largest cofactor
        // gives a stable normal even for nearly vertical walls.
        let (mut xx, mut yy, mut zz, mut xy, mut xz, mut yz) = (0., 0., 0., 0., 0., 0.);
        for a in i - 1..=i + 1 {
            for b in j - 1..=j + 1 {
                for c in k - 1..=k + 1 {
                    let Some(cell) = self.voxels.get(&[a, b, c]) else {
                        continue;
                    };
                    let [u, v, w] = cell.center();
                    let (u, v, w) = (u - x, v - y, w - z);
                    xx += u * u;
                    yy += v * v;
                    zz += w * w;
                    xy += u * v;
                    xz += u * w;
                    yz += v * w;
                }
            }
        }
        let (a, b, c) = (yy * zz - yz * yz, xx * zz - xz * xz, xx * yy - xy * xy);
        let [nx, ny, nz] = if a.max(b).max(c) < 1e-6 {
            outward
        } else if a >= b && a >= c {
            [a, xz * yz - xy * zz, xy * yz - xz * yy]
        } else if b >= c {
            [xz * yz - xy * zz, b, xy * xz - xx * yz]
        } else {
            [xy * yz - xz * yy, xy * xz - xx * yz, c]
        };
        let orientation = (nx * outward[0] + ny * outward[1] + nz * outward[2]).signum();
        let magnitude = (nx * nx + ny * ny + nz * nz).sqrt().max(1e-8);
        let diffuse = orientation * (-0.52 * nx - 0.35 * ny + 0.78 * nz) / magnitude;
        (0.8 + 0.35 * diffuse).clamp(0.45, 1.15)
    }
}

struct PreviewPathRange {
    start: usize,
    end_exclusive: usize,
    role: ToolpathRole,
}

struct FlattenedPreviewPaths {
    segments: Vec<[f32; 7]>,
    paths: Vec<PreviewPathRange>,
}

#[derive(Debug)]
struct PreviewPath {
    order: usize,
    layer: usize,
    role: ToolpathRole,
    tool: usize,
    segments: Vec<[f32; 7]>,
}

#[derive(Default)]
struct PreviewPathAccumulator {
    surface: Option<SurfaceGrid>,
    paths: Vec<PreviewPath>,
    current: Option<PreviewPath>,
    retained_segments: usize,
    next_order: usize,
}

impl PreviewPathAccumulator {
    fn push(&mut self, layer: usize, role: ToolpathRole, tool: usize, segment: [f32; 7]) {
        // Include tessellated arcs and paths that the independent line budget may drop.
        if let Some(grid) = &mut self.surface
            && !grid.sample(segment, role, tool)
        {
            self.surface = None;
        }
        let continues_current = self
            .current
            .as_ref()
            .is_some_and(|path| path.layer == layer && path.role == role && path.tool == tool);
        if !continues_current {
            self.finish_current();
            self.current = Some(PreviewPath {
                order: self.next_order,
                layer,
                role,
                tool,
                // Infill and support often consist of many independent
                // one-segment paths. Avoid reserving four records for each.
                segments: if matches!(role, ToolpathRole::OuterWall | ToolpathRole::InnerWall) {
                    Vec::new()
                } else {
                    Vec::with_capacity(1)
                },
            });
            self.next_order = self.next_order.saturating_add(1);
        }
        if let Some(current) = self.current.as_mut() {
            current.segments.push(segment);
            if current.segments.len() > PREVIEW_COMPACTION_THRESHOLD {
                current.segments = simplify_continuous_path(
                    std::mem::take(&mut current.segments),
                    MAX_PREVIEW_SEGMENTS,
                );
            }
        }
    }

    fn break_path(&mut self) {
        self.finish_current();
    }

    fn finish(mut self) -> FlattenedPreviewPaths {
        self.finish_current();
        if self.retained_segments > MAX_PREVIEW_SEGMENTS {
            self.compact();
        }
        let mut segments = Vec::with_capacity(self.retained_segments);
        let mut paths = Vec::with_capacity(self.paths.len());
        for path in self.paths {
            let start = segments.len();
            segments.extend(path.segments);
            paths.push(PreviewPathRange {
                start,
                end_exclusive: segments.len(),
                role: path.role,
            });
        }
        FlattenedPreviewPaths { segments, paths }
    }

    fn finish_current(&mut self) {
        let Some(path) = self.current.take() else {
            return;
        };
        if path.segments.is_empty() {
            return;
        }
        self.retained_segments = self.retained_segments.saturating_add(path.segments.len());
        self.paths.push(path);
        if self.retained_segments > PREVIEW_COMPACTION_THRESHOLD {
            self.compact();
        }
    }

    fn compact(&mut self) {
        self.paths = compact_preview_paths(std::mem::take(&mut self.paths), MAX_PREVIEW_SEGMENTS);
        self.retained_segments = self.paths.iter().map(|path| path.segments.len()).sum();
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
#[repr(u8)]
enum ToolpathRole {
    OuterWall = 0,
    InnerWall = 1,
    Infill = 2,
    TopSurface = 3,
    InternalSolid = 4,
    Support = 5,
    Bridge = 6,
    Adhesion = 7,
    #[default]
    Other = 8,
    BottomSurface = 9,
}

impl ToolpathRole {
    const COUNT: usize = 10;

    fn from_label(label: &str) -> Self {
        let normalized = label.trim().to_ascii_lowercase();
        // Cura uses hyphens and uppercase tokens, while Prusa/Orca use words.
        // A support interface or overhang perimeter has a more specific role
        // than the generic wall/solid infill text it may also contain.
        if normalized.contains("support") {
            Self::Support
        } else if normalized.contains("bridge") || normalized.contains("overhang") {
            Self::Bridge
        } else if normalized == "wall-outer"
            || normalized.contains("outer wall")
            || normalized.contains("external perimeter")
        {
            Self::OuterWall
        } else if normalized == "wall-inner"
            || normalized.contains("inner wall")
            || normalized.contains("perimeter")
        {
            Self::InnerWall
        } else if normalized.contains("skirt")
            || normalized.contains("brim")
            || normalized.contains("raft")
        {
            Self::Adhesion
        } else if normalized.contains("top surface")
            || normalized.contains("top solid")
            || normalized == "ironing"
        {
            Self::TopSurface
        } else if normalized.contains("bottom surface") || normalized.contains("bottom solid") {
            Self::BottomSurface
        } else if normalized.contains("solid")
            || matches!(normalized.as_str(), "skin" | "gap fill" | "gap infill")
        {
            Self::InternalSolid
        } else if normalized.contains("infill") || normalized == "fill" {
            Self::Infill
        } else {
            Self::Other
        }
    }

    fn code(self) -> f32 {
        self as u8 as f32
    }
}

fn simplify_continuous_path(segments: Vec<[f32; 7]>, limit: usize) -> Vec<[f32; 7]> {
    if segments.len() <= limit {
        return segments;
    }
    if limit == 0 {
        return Vec::new();
    }

    // Even before compaction a path stays below 240,002 vertices. Two
    // packed u32 links use eight bytes per vertex on ARM64, instead of two
    // Option<usize> values plus a removed bitmap. A sentinel marks each end.
    const NONE: u32 = u32::MAX;
    let last = segments.len() as u32;
    let mut links: Vec<[u32; 2]> = (0..=last)
        .map(|index| {
            [
                index.wrapping_sub(1),
                if index == last { NONE } else { index + 1 },
            ]
        })
        .collect();
    let mut generations = vec![0_u32; segments.len() + 1];
    let initial = (1..last)
        .map(|index| PathVertexCandidate {
            area: path_vertex_area(&segments, index - 1, index, index + 1),
            index,
            generation: 0,
        })
        .collect::<Vec<_>>();
    let mut candidates = BinaryHeap::from(initial);

    let mut remaining_segments = segments.len();
    let mut minimum_area = 0.0_f64;
    while remaining_segments > limit {
        let Some(candidate) = candidates.pop() else {
            break;
        };
        let index = candidate.index as usize;
        let [left, right] = links[index];
        if left == NONE || right == NONE || generations[index] != candidate.generation {
            continue;
        }

        links[index] = [NONE; 2];
        links[right as usize][0] = left;
        links[left as usize][1] = right;
        remaining_segments -= 1;
        minimum_area = minimum_area.max(candidate.area);

        for neighbor in [left, right] {
            let [neighbor_left, neighbor_right] = links[neighbor as usize];
            if neighbor_left == NONE || neighbor_right == NONE {
                continue;
            }
            let generation = &mut generations[neighbor as usize];
            *generation = generation.wrapping_add(1);
            candidates.push(PathVertexCandidate {
                area: path_vertex_area(&segments, neighbor_left, neighbor, neighbor_right)
                    .max(minimum_area),
                index: neighbor,
                generation: *generation,
            });
        }
    }
    drop(candidates);
    drop(generations);

    // Traverse the surviving chain directly. No second vector of retained
    // indices or scan of discarded vertices is needed.
    let mut simplified = Vec::with_capacity(remaining_segments);
    let mut previous = 0;
    while links[previous][1] != NONE {
        let next = links[previous][1] as usize;
        let start = path_vertex(&segments, previous);
        let end = path_vertex(&segments, next);
        let metadata = segments[next - 1];
        simplified.push([
            start[0],
            start[1],
            end[0],
            end[1],
            metadata[4],
            metadata[5],
            metadata[6],
        ]);
        previous = next;
    }
    simplified
}

#[derive(Clone, Copy, Debug)]
struct PathVertexCandidate {
    area: f64,
    index: u32,
    generation: u32,
}

impl PartialEq for PathVertexCandidate {
    fn eq(&self, other: &Self) -> bool {
        self.area.to_bits() == other.area.to_bits()
            && self.index == other.index
            && self.generation == other.generation
    }
}

impl Eq for PathVertexCandidate {}

impl PartialOrd for PathVertexCandidate {
    fn partial_cmp(&self, other: &Self) -> Option<CmpOrdering> {
        Some(self.cmp(other))
    }
}

impl Ord for PathVertexCandidate {
    fn cmp(&self, other: &Self) -> CmpOrdering {
        other
            .area
            .total_cmp(&self.area)
            .then_with(|| other.index.cmp(&self.index))
            .then_with(|| other.generation.cmp(&self.generation))
    }
}

fn path_vertex(segments: &[[f32; 7]], index: usize) -> [f32; 2] {
    if index == 0 {
        [segments[0][0], segments[0][1]]
    } else {
        [segments[index - 1][2], segments[index - 1][3]]
    }
}

fn path_vertex_area(segments: &[[f32; 7]], left: u32, center: u32, right: u32) -> f64 {
    let [a, b, c] = [left, center, right].map(|i| path_vertex(segments, i as usize));
    let [abx, aby, acx, acy] = [b[0] - a[0], b[1] - a[1], c[0] - a[0], c[1] - a[1]].map(f64::from);
    let planar = abx * acy - aby * acx;
    // A geometrically straight XY pass may still carry a non-planar top
    // correction. Include the Z variation when ranking vertices for removal.
    let [az, bz, cz] =
        [left, center, right].map(|i| f64::from(segments[i.saturating_sub(1) as usize][4]));
    if az == bz && bz == cz {
        return planar.abs() * 0.5;
    }
    let xz = abx * (cz - az) - (bz - az) * acx;
    let yz = aby * (cz - az) - (bz - az) * acy;
    (planar * planar + xz * xz + yz * yz).sqrt() * 0.5
}

fn compact_preview_paths(mut paths: Vec<PreviewPath>, limit: usize) -> Vec<PreviewPath> {
    if limit == 0 {
        return Vec::new();
    }
    let total_segments: usize = paths.iter().map(|path| path.segments.len()).sum();
    if total_segments <= limit {
        return paths;
    }
    if paths.len() == 1 {
        paths[0].segments = simplify_continuous_path(std::mem::take(&mut paths[0].segments), limit);
        return paths;
    }

    // A whole-path sampler leaves only a handful of complete layers on a dense
    // model. The result is technically connected but looks like floating
    // spaghetti. Give exterior/surface roles most of the budget, then simplify
    // every retained loop so the silhouette remains present across the height.
    const ROLE_WEIGHTS: [usize; ToolpathRole::COUNT] = [
        50, // outer wall
        5,  // inner wall
        2,  // sparse infill
        12, // top surface
        3,  // internal solid
        7,  // support
        8,  // bridge
        2,  // adhesion
        1,  // other
        10, // bottom surface
    ];
    let mut role_paths: [Vec<PreviewPath>; ToolpathRole::COUNT] =
        std::array::from_fn(|_| Vec::new());
    for path in paths {
        role_paths[path.role as usize].push(path);
    }
    let role_totals: [usize; ToolpathRole::COUNT] = std::array::from_fn(|role| {
        role_paths[role]
            .iter()
            .map(|path| path.segments.len())
            .sum()
    });
    let present_weight: usize = (0..ToolpathRole::COUNT)
        .filter(|role| role_totals[*role] > 0)
        .map(|role| ROLE_WEIGHTS[role])
        .sum();
    let mut role_budgets = [0usize; ToolpathRole::COUNT];
    if present_weight > 0 {
        for role in 0..ToolpathRole::COUNT {
            role_budgets[role] =
                role_totals[role].min(limit.saturating_mul(ROLE_WEIGHTS[role]) / present_weight);
        }
    }
    let priority = [0usize, 3, 9, 6, 5, 1, 4, 7, 2, 8];
    let mut remaining = limit.saturating_sub(role_budgets.iter().sum());
    for role in priority {
        let extra = role_totals[role]
            .saturating_sub(role_budgets[role])
            .min(remaining);
        role_budgets[role] += extra;
        remaining -= extra;
    }

    let mut compacted = Vec::new();
    for role in 0..ToolpathRole::COUNT {
        compacted.extend(compact_tool_paths(
            std::mem::take(&mut role_paths[role]),
            role_budgets[role],
            role,
        ));
    }
    compacted.sort_unstable_by_key(|path| path.order);
    compacted
}

// A small filament inlay can disappear if its paths fall between evenly
// sampled layers of a much larger tool. Protect each tool within its role
// before distributing remaining segments in proportion to original detail.
fn compact_tool_paths(paths: Vec<PreviewPath>, budget: usize, role: usize) -> Vec<PreviewPath> {
    let Some(first) = paths.first() else {
        return paths;
    };
    if budget == 0 || paths.iter().all(|path| path.tool == first.tool) {
        return compact_role_paths(paths, budget, role);
    }
    let mut totals = [0usize; TOOLPATH_TOOL_COUNT];
    for path in &paths {
        totals[path.tool] += path.segments.len();
    }
    let total: usize = totals.iter().sum();
    if total <= budget {
        return paths;
    }
    let mut allocation = totals.map(|count| count.min(3));
    let reserved: usize = allocation.iter().sum();
    if reserved > budget {
        return compact_role_paths(paths, budget, role);
    }
    let mut available = budget - reserved;
    let mut needed = total - reserved;
    for (amount, count) in allocation.iter_mut().zip(totals) {
        let unmet = count - *amount;
        if unmet != 0 {
            let extra = (available as u64 * unmet as u64 / needed as u64) as usize;
            available -= extra;
            needed -= unmet;
            *amount += extra;
        }
    }
    let mut by_tool: [Vec<PreviewPath>; TOOLPATH_TOOL_COUNT] = std::array::from_fn(|_| Vec::new());
    for path in paths {
        by_tool[path.tool].push(path);
    }
    by_tool
        .into_iter()
        .zip(allocation)
        .flat_map(|(group, limit)| compact_role_paths(group, limit, role))
        .collect()
}

fn compact_role_paths(paths: Vec<PreviewPath>, budget: usize, role: usize) -> Vec<PreviewPath> {
    if budget == 0 || paths.is_empty() {
        return Vec::new();
    }
    let total: usize = paths.iter().map(|path| path.segments.len()).sum();
    if total <= budget {
        return paths;
    }

    let minimum_for = |path: &PreviewPath| {
        let preferred = if matches!(role, 0 | 3 | 5 | 6 | 9) {
            3
        } else {
            2
        };
        path.segments.len().min(preferred)
    };
    let minimum_total: usize = paths.iter().map(minimum_for).sum();
    let mut allocations = vec![0usize; paths.len()];
    if minimum_total <= budget {
        for (index, path) in paths.iter().enumerate() {
            allocations[index] = minimum_for(path);
        }
        let remaining = budget - minimum_total;
        let possible_extra: usize = paths
            .iter()
            .zip(&allocations)
            .map(|(path, allocation)| path.segments.len() - allocation)
            .sum();
        if possible_extra > 0 {
            for (index, path) in paths.iter().enumerate() {
                let extra = path.segments.len() - allocations[index];
                allocations[index] += remaining.saturating_mul(extra) / possible_extra;
            }
            let mut leftover = budget.saturating_sub(allocations.iter().sum());
            while leftover > 0 {
                let mut progressed = false;
                for (allocation, path) in allocations.iter_mut().zip(&paths) {
                    if *allocation < path.segments.len() {
                        *allocation += 1;
                        leftover -= 1;
                        progressed = true;
                        if leftover == 0 {
                            break;
                        }
                    }
                }
                if !progressed {
                    break;
                }
            }
        }
    } else {
        let average_minimum = minimum_total as f64 / paths.len() as f64;
        let target_count =
            ((budget as f64 / average_minimum).floor() as usize).clamp(1, paths.len());
        let mut used = 0usize;
        for selection in 0..target_count {
            let index = if target_count == 1 {
                paths.len() / 2
            } else {
                selection * (paths.len() - 1) / (target_count - 1)
            };
            let allocation = minimum_for(&paths[index]).min(budget - used);
            allocations[index] = allocation;
            used += allocation;
        }
    }

    paths
        .into_iter()
        .zip(allocations)
        .filter_map(|(mut path, allocation)| {
            if allocation == 0 {
                None
            } else {
                path.segments = simplify_continuous_path(path.segments, allocation);
                Some(path)
            }
        })
        .collect()
}

#[derive(Serialize)]
struct ErrorResponse<'a> {
    ok: bool,
    error: &'a str,
}

trait ReadSeek: Read + Seek {}

impl<T: Read + Seek> ReadSeek for T {}

struct LineBoundedReader<R> {
    inner: R,
    bytes_since_newline: usize,
}

impl<R> LineBoundedReader<R> {
    fn new(inner: R) -> Self {
        Self {
            inner,
            bytes_since_newline: 0,
        }
    }
}

impl<R: Read> Read for LineBoundedReader<R> {
    fn read(&mut self, buffer: &mut [u8]) -> std::io::Result<usize> {
        let count = self.inner.read(buffer)?;
        for byte in &buffer[..count] {
            if *byte == b'\n' {
                self.bytes_since_newline = 0;
            } else {
                self.bytes_since_newline = self
                    .bytes_since_newline
                    .checked_add(1)
                    .ok_or_else(|| std::io::Error::other("text line length overflow"))?;
                if self.bytes_since_newline > MAX_TEXT_LINE_BYTES {
                    return Err(std::io::Error::new(
                        std::io::ErrorKind::InvalidData,
                        "text line exceeds the supported limit",
                    ));
                }
            }
        }
        Ok(count)
    }
}

impl<R: Seek> Seek for LineBoundedReader<R> {
    fn seek(&mut self, position: SeekFrom) -> std::io::Result<u64> {
        let offset = self.inner.seek(position)?;
        self.bytes_since_newline = 0;
        Ok(offset)
    }
}

fn open_regular_file(path: &str) -> Result<File, EngineError> {
    let file = File::open(path)?;
    if !file.metadata()?.is_file() {
        return Err(EngineError::Parse(
            "Input must be a regular file".to_owned(),
        ));
    }
    Ok(file)
}

fn open_stl_input(path: &str) -> Result<Box<dyn ReadSeek>, EngineError> {
    let mut file = open_regular_file(path)?;
    let size = file.metadata()?.len();
    if size == 0 {
        return Err(EngineError::Empty);
    }
    if size > MAX_MODEL_IMPORT_BYTES {
        return Err(EngineError::Parse(
            "STL exceeds the supported import size".to_owned(),
        ));
    }
    let mut prefix = [0u8; 6];
    let prefix_length = file.read(&mut prefix)?;
    file.seek(SeekFrom::Start(0))?;
    if prefix_length == prefix.len() && prefix == *b"solid " {
        Ok(Box::new(LineBoundedReader::new(file)))
    } else {
        Ok(Box::new(file))
    }
}

fn validate_triangle(triangle: &stl_io::Triangle) -> Result<(), EngineError> {
    let invalid_normal = triangle
        .normal
        .0
        .iter()
        .any(|value| !value.is_finite() || value.abs() > MAX_STL_COORDINATE_ABS_MM);
    let invalid_vertex = triangle
        .vertices
        .iter()
        .flat_map(|vertex| vertex.0)
        .any(|value| !value.is_finite() || value.abs() > MAX_STL_COORDINATE_ABS_MM);
    if invalid_normal || invalid_vertex {
        return Err(EngineError::Parse(
            "STL contains an invalid or out-of-range coordinate".to_owned(),
        ));
    }
    Ok(())
}

struct TemporaryOutput {
    path: PathBuf,
    committed: bool,
}

impl Drop for TemporaryOutput {
    fn drop(&mut self) {
        if !self.committed {
            let _ = std::fs::remove_file(&self.path);
        }
    }
}

fn create_temporary_output(output_path: &Path) -> Result<(File, TemporaryOutput), EngineError> {
    let parent = output_path.parent().unwrap_or_else(|| Path::new("."));
    let file_name = output_path
        .file_name()
        .and_then(|value| value.to_str())
        .unwrap_or("model.stl");
    for _ in 0..128 {
        let sequence = TEMP_OUTPUT_SEQUENCE.fetch_add(1, Ordering::Relaxed);
        let path = parent.join(format!(
            ".{file_name}.{}.{}.tmp",
            std::process::id(),
            sequence
        ));
        match OpenOptions::new().write(true).create_new(true).open(&path) {
            Ok(file) => {
                return Ok((
                    file,
                    TemporaryOutput {
                        path,
                        committed: false,
                    },
                ));
            }
            Err(error) if error.kind() == std::io::ErrorKind::AlreadyExists => continue,
            Err(error) => return Err(error.into()),
        }
    }
    Err(EngineError::Parse(
        "Unable to reserve a temporary STL output".to_owned(),
    ))
}

fn inspect_stl(path: &str) -> Result<StlInspection, EngineError> {
    let mut file = open_stl_input(path)?;
    let triangles = stl_io::create_stl_reader(&mut file)
        .map_err(|error| EngineError::Parse(error.to_string()))?;
    let mut triangle_count = 0usize;
    let mut surface_triangle_count = 0usize;
    let mut min = [f32::INFINITY; 3];
    let mut max = [f32::NEG_INFINITY; 3];
    let mut preview_triangles = Vec::with_capacity(PREVIEW_TRIANGLE_LIMIT);
    let mut preview_triangle_indices = Vec::with_capacity(PREVIEW_TRIANGLE_LIMIT);
    // Most models fit the interaction mesh, so do not reserve the larger visual LOD up front.
    let mut detail_preview_triangles = Vec::new();

    for triangle in triangles {
        let triangle = triangle.map_err(|error| EngineError::Parse(error.to_string()))?;
        validate_triangle(&triangle)?;
        let vertices = triangle.vertices.map(|vertex| vertex.0);
        let ordinal = triangle_count;
        triangle_count = triangle_count
            .checked_add(1)
            .ok_or_else(|| EngineError::Parse("STL contains too many triangles".to_owned()))?;
        if triangle_area_squared(vertices) <= f32::EPSILON {
            continue;
        }
        surface_triangle_count = surface_triangle_count.checked_add(1).ok_or_else(|| {
            EngineError::Parse("STL contains too many surface triangles".to_owned())
        })?;
        for vertex in vertices {
            for axis in 0..3 {
                min[axis] = min[axis].min(vertex[axis]);
                max[axis] = max[axis].max(vertex[axis]);
            }
        }
        let [a, b, c] = vertices;
        let packed = [a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2]];
        if preview_triangles.len() < PREVIEW_TRIANGLE_LIMIT {
            preview_triangles.push(packed);
            preview_triangle_indices.push(ordinal);
        }
        if surface_triangle_count > PREVIEW_TRIANGLE_LIMIT
            && detail_preview_triangles.len() < DETAIL_PREVIEW_TRIANGLE_LIMIT
        {
            if detail_preview_triangles.is_empty() {
                detail_preview_triangles.reserve(DETAIL_PREVIEW_TRIANGLE_LIMIT);
                detail_preview_triangles.extend_from_slice(&preview_triangles);
            }
            detail_preview_triangles.push(packed);
        }
    }
    if surface_triangle_count == 0 {
        return Err(EngineError::Empty);
    }

    if surface_triangle_count > PREVIEW_TRIANGLE_LIMIT {
        let clustered = clustered_stl_preview(
            path,
            min,
            max,
            PREVIEW_TRIANGLE_LIMIT,
            PREVIEW_CLUSTER_START_RESOLUTION,
        )?;
        preview_triangles = clustered.triangles;
        preview_triangle_indices = clustered.source_indices;
    }
    if surface_triangle_count > DETAIL_PREVIEW_TRIANGLE_LIMIT {
        detail_preview_triangles = clustered_stl_preview(
            path,
            min,
            max,
            DETAIL_PREVIEW_TRIANGLE_LIMIT,
            DETAIL_PREVIEW_CLUSTER_START_RESOLUTION,
        )?
        .triangles;
    }
    let coarse_preview_triangles = if preview_triangles.len() > COARSE_PREVIEW_TRIANGLE_LIMIT {
        clustered_packed_preview(
            &preview_triangles,
            min,
            max,
            COARSE_PREVIEW_TRIANGLE_LIMIT,
            COARSE_PREVIEW_CLUSTER_START_RESOLUTION,
        )?
    } else {
        Vec::new()
    };

    Ok(StlInspection {
        triangles: triangle_count,
        min_mm: min,
        max_mm: max,
        preview_triangles,
        preview_triangle_indices,
        detail_preview_triangles,
        coarse_preview_triangles,
    })
}

fn clustered_stl_preview(
    path: &str,
    min: [f32; 3],
    max: [f32; 3],
    triangle_limit: usize,
    start_resolution: u16,
) -> Result<PreviewClusterResult, EngineError> {
    // Keeping every Nth source triangle produces isolated flakes on dense meshes.
    // Vertex clustering instead collapses neighboring facets onto shared cells so
    // the bounded Android preview remains a connected, opaque surface.
    let mut resolution = start_resolution;
    loop {
        if let Some(result) =
            clustered_stl_preview_at_resolution(path, min, max, resolution, triangle_limit)?
        {
            if result.triangles.len() <= triangle_limit || resolution <= 2 {
                return Ok(result);
            }
            let ratio = (triangle_limit as f64 / result.triangles.len() as f64).sqrt() * 0.9;
            let next =
                ((resolution as f64 * ratio).floor() as u16).clamp(2, resolution.saturating_sub(1));
            resolution = next;
        } else {
            resolution = (resolution / 2).max(2);
        }
    }
}

fn clustered_packed_preview(
    triangles: &[[f32; 9]],
    min: [f32; 3],
    max: [f32; 3],
    triangle_limit: usize,
    start_resolution: u16,
) -> Result<Vec<[f32; 9]>, EngineError> {
    let mut resolution = start_resolution;
    loop {
        if let Some(result) =
            clustered_packed_preview_at_resolution(triangles, min, max, resolution, triangle_limit)?
        {
            if result.len() <= triangle_limit || resolution <= 2 {
                return Ok(result);
            }
            let ratio = (triangle_limit as f64 / result.len() as f64).sqrt() * 0.9;
            resolution =
                ((resolution as f64 * ratio).floor() as u16).clamp(2, resolution.saturating_sub(1));
        } else {
            resolution = (resolution / 2).max(2);
        }
    }
}

fn clustered_packed_preview_at_resolution(
    triangles: &[[f32; 9]],
    min: [f32; 3],
    max: [f32; 3],
    resolution: u16,
    triangle_limit: usize,
) -> Result<Option<Vec<[f32; 9]>>, EngineError> {
    let mut cells = HashMap::<PreviewCell, PreviewCellAccumulator>::new();
    let mut seen_triangles = HashSet::<[PreviewCell; 3]>::new();
    let mut clustered_triangles = Vec::new();
    for packed in triangles {
        let vertices = [
            [packed[0], packed[1], packed[2]],
            [packed[3], packed[4], packed[5]],
            [packed[6], packed[7], packed[8]],
        ];
        let triangle_cells = vertices.map(|vertex| preview_cell(vertex, min, max, resolution));
        for (cell, vertex) in triangle_cells.into_iter().zip(vertices) {
            let accumulator = cells.entry(cell).or_default();
            for (axis, value) in vertex.into_iter().enumerate() {
                accumulator.sums[axis] += value as f64;
            }
            accumulator.samples = accumulator.samples.saturating_add(1);
        }
        if triangle_cells[0] == triangle_cells[1]
            || triangle_cells[1] == triangle_cells[2]
            || triangle_cells[2] == triangle_cells[0]
        {
            continue;
        }
        let mut canonical = triangle_cells;
        canonical.sort_unstable();
        if seen_triangles.insert(canonical) {
            clustered_triangles.push(triangle_cells);
            if clustered_triangles.len() > triangle_limit.saturating_mul(8) {
                return Ok(None);
            }
        }
    }

    let mut result = Vec::with_capacity(clustered_triangles.len());
    for triangle_cells in clustered_triangles {
        let mut vertices = [[0.0_f32; 3]; 3];
        for (index, cell) in triangle_cells.into_iter().enumerate() {
            let accumulator = cells.get(&cell).ok_or_else(|| {
                EngineError::Parse("Coarse STL preview lost vertex state".to_owned())
            })?;
            if accumulator.samples == 0 {
                return Err(EngineError::Parse(
                    "Coarse STL preview produced an empty vertex".to_owned(),
                ));
            }
            vertices[index] = accumulator
                .sums
                .map(|sum| (sum / accumulator.samples as f64) as f32);
        }
        if triangle_area_squared(vertices) <= f32::EPSILON {
            continue;
        }
        let [a, b, c] = vertices;
        result.push([a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2]]);
    }
    Ok(Some(result))
}

fn clustered_stl_preview_at_resolution(
    path: &str,
    min: [f32; 3],
    max: [f32; 3],
    resolution: u16,
    triangle_limit: usize,
) -> Result<Option<PreviewClusterResult>, EngineError> {
    let mut file = open_stl_input(path)?;
    let triangles = stl_io::create_stl_reader(&mut file)
        .map_err(|error| EngineError::Parse(error.to_string()))?;
    let mut cells = HashMap::<PreviewCell, PreviewCellAccumulator>::new();
    let mut seen_triangles = HashSet::<[PreviewCell; 3]>::new();
    let mut clustered_triangles = Vec::new();

    for (source_index, triangle) in triangles.enumerate() {
        let triangle = triangle.map_err(|error| EngineError::Parse(error.to_string()))?;
        validate_triangle(&triangle)?;
        let vertices = triangle.vertices.map(|vertex| vertex.0);
        if triangle_area_squared(vertices) <= f32::EPSILON {
            continue;
        }
        let triangle_cells = vertices.map(|vertex| preview_cell(vertex, min, max, resolution));
        for (cell, vertex) in triangle_cells.into_iter().zip(vertices) {
            let accumulator = cells.entry(cell).or_default();
            for (axis, value) in vertex.into_iter().enumerate() {
                accumulator.sums[axis] += value as f64;
            }
            accumulator.samples = accumulator.samples.saturating_add(1);
        }
        if triangle_cells[0] == triangle_cells[1]
            || triangle_cells[1] == triangle_cells[2]
            || triangle_cells[2] == triangle_cells[0]
        {
            continue;
        }
        let mut canonical = triangle_cells;
        canonical.sort_unstable();
        if seen_triangles.insert(canonical) {
            clustered_triangles.push(PreviewClusterTriangle {
                cells: triangle_cells,
                source_index,
            });
            if clustered_triangles.len() > triangle_limit.saturating_mul(8) {
                return Ok(None);
            }
        }
    }

    let mut preview_triangles = Vec::with_capacity(clustered_triangles.len());
    let mut source_indices = Vec::with_capacity(clustered_triangles.len());
    for triangle in clustered_triangles {
        let mut vertices = [[0.0_f32; 3]; 3];
        for (index, cell) in triangle.cells.into_iter().enumerate() {
            let accumulator = cells.get(&cell).ok_or_else(|| {
                EngineError::Parse("STL preview clustering lost vertex state".to_owned())
            })?;
            if accumulator.samples == 0 {
                return Err(EngineError::Parse(
                    "STL preview clustering produced an empty vertex".to_owned(),
                ));
            }
            vertices[index] = accumulator
                .sums
                .map(|sum| (sum / accumulator.samples as f64) as f32);
        }
        if triangle_area_squared(vertices) <= f32::EPSILON {
            continue;
        }
        let [a, b, c] = vertices;
        preview_triangles.push([a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2]]);
        source_indices.push(triangle.source_index);
    }
    Ok(Some(PreviewClusterResult {
        triangles: preview_triangles,
        source_indices,
    }))
}

fn preview_cell(vertex: [f32; 3], min: [f32; 3], max: [f32; 3], resolution: u16) -> PreviewCell {
    let coordinate = |axis: usize| {
        let span = max[axis] - min[axis];
        if span <= f32::EPSILON {
            return 0;
        }
        (((vertex[axis] - min[axis]) / span * resolution as f32).floor() as i32)
            .clamp(0, resolution as i32 - 1) as u16
    };
    PreviewCell {
        x: coordinate(0),
        y: coordinate(1),
        z: coordinate(2),
    }
}

fn model_preview_payload(inspection: StlInspection) -> Result<Vec<f32>, EngineError> {
    let preview_count = inspection.preview_triangles.len();
    let detail_preview_count = inspection.detail_preview_triangles.len();
    let coarse_preview_count = inspection.coarse_preview_triangles.len();
    if preview_count == 0
        || preview_count > PREVIEW_TRIANGLE_LIMIT
        || preview_count != inspection.preview_triangle_indices.len()
        || detail_preview_count > DETAIL_PREVIEW_TRIANGLE_LIMIT
        || (detail_preview_count != 0 && detail_preview_count < preview_count)
        || coarse_preview_count > COARSE_PREVIEW_TRIANGLE_LIMIT
        || (coarse_preview_count != 0 && coarse_preview_count > preview_count)
        || inspection.triangles > MODEL_PREVIEW_MAX_EXACT_INTEGER
    {
        return Err(EngineError::Parse(
            "STL preview payload is inconsistent".to_owned(),
        ));
    }
    let payload_floats = MODEL_PREVIEW_HEADER_FLOATS
        .checked_add(
            preview_count
                .checked_mul(10)
                .ok_or_else(|| EngineError::Parse("STL preview payload is too large".to_owned()))?,
        )
        .and_then(|size| size.checked_add(detail_preview_count.checked_mul(9)?))
        .and_then(|size| size.checked_add(coarse_preview_count.checked_mul(9)?))
        .ok_or_else(|| EngineError::Parse("STL preview payload is too large".to_owned()))?;
    let mut payload = Vec::with_capacity(payload_floats);
    payload.extend_from_slice(&[
        MODEL_PREVIEW_PAYLOAD_MAGIC,
        MODEL_PREVIEW_PAYLOAD_VERSION,
        inspection.triangles as f32,
        inspection.min_mm[0],
        inspection.min_mm[1],
        inspection.min_mm[2],
        inspection.max_mm[0],
        inspection.max_mm[1],
        inspection.max_mm[2],
        preview_count as f32,
        detail_preview_count as f32,
        coarse_preview_count as f32,
    ]);
    for triangle in inspection.preview_triangles {
        payload.extend_from_slice(&triangle);
    }
    for source_index in inspection.preview_triangle_indices {
        payload.push(source_index as f32);
    }
    for triangle in inspection.detail_preview_triangles {
        payload.extend_from_slice(&triangle);
    }
    for triangle in inspection.coarse_preview_triangles {
        payload.extend_from_slice(&triangle);
    }
    if payload.len() != payload_floats {
        return Err(EngineError::Parse(
            "STL preview payload length is inconsistent".to_owned(),
        ));
    }
    Ok(payload)
}

fn triangle_area_squared(vertices: [[f32; 3]; 3]) -> f32 {
    let [a, b, c] = vertices;
    let ab = [b[0] - a[0], b[1] - a[1], b[2] - a[2]];
    let ac = [c[0] - a[0], c[1] - a[1], c[2] - a[2]];
    let cross = [
        ab[1] * ac[2] - ab[2] * ac[1],
        ab[2] * ac[0] - ab[0] * ac[2],
        ab[0] * ac[1] - ab[1] * ac[0],
    ];
    cross.into_iter().map(|value| value * value).sum()
}

fn rotate_vertex(mut vertex: [f32; 3], rotation_deg: [f32; 3]) -> [f32; 3] {
    let [rx, ry, rz] = rotation_deg.map(f32::to_radians);
    let (sin_x, cos_x) = rx.sin_cos();
    let (sin_y, cos_y) = ry.sin_cos();
    let (sin_z, cos_z) = rz.sin_cos();

    vertex = [
        vertex[0],
        vertex[1] * cos_x - vertex[2] * sin_x,
        vertex[1] * sin_x + vertex[2] * cos_x,
    ];
    vertex = [
        vertex[0] * cos_y + vertex[2] * sin_y,
        vertex[1],
        -vertex[0] * sin_y + vertex[2] * cos_y,
    ];
    [
        vertex[0] * cos_z - vertex[1] * sin_z,
        vertex[0] * sin_z + vertex[1] * cos_z,
        vertex[2],
    ]
}

fn transformed_vertex(
    vertex: [f32; 3],
    source_center: [f32; 3],
    transformed_min_z: f32,
    transform: &StlTransform,
) -> [f32; 3] {
    let rotated = rotate_vertex(
        local_vertex(vertex, source_center, transform),
        transform.rotation_deg,
    );
    [
        rotated[0] + transform.bed_center_mm[0] + transform.offset_mm[0],
        rotated[1] + transform.bed_center_mm[1] + transform.offset_mm[1],
        rotated[2] - transformed_min_z + transform.offset_z_mm,
    ]
}

fn local_vertex(vertex: [f32; 3], source_center: [f32; 3], transform: &StlTransform) -> [f32; 3] {
    let scales = transform.scales();
    [
        (vertex[0] - source_center[0]) * scales[0] * if transform.mirror[0] { -1.0 } else { 1.0 },
        (vertex[1] - source_center[1]) * scales[1] * if transform.mirror[1] { -1.0 } else { 1.0 },
        (vertex[2] - source_center[2]) * scales[2] * if transform.mirror[2] { -1.0 } else { 1.0 },
    ]
}

fn triangle_normal(vertices: [[f32; 3]; 3]) -> [f32; 3] {
    let u = [
        vertices[1][0] - vertices[0][0],
        vertices[1][1] - vertices[0][1],
        vertices[1][2] - vertices[0][2],
    ];
    let v = [
        vertices[2][0] - vertices[0][0],
        vertices[2][1] - vertices[0][1],
        vertices[2][2] - vertices[0][2],
    ];
    let normal = [
        u[1] * v[2] - u[2] * v[1],
        u[2] * v[0] - u[0] * v[2],
        u[0] * v[1] - u[1] * v[0],
    ];
    let length = (normal[0].powi(2) + normal[1].powi(2) + normal[2].powi(2)).sqrt();
    if length <= f32::EPSILON {
        [0.0, 0.0, 0.0]
    } else {
        [normal[0] / length, normal[1] / length, normal[2] / length]
    }
}

type Matrix3 = [[f32; 3]; 3];

fn rotation_matrix(rotation_deg: [f32; 3]) -> Matrix3 {
    let x = rotate_vertex([1.0, 0.0, 0.0], rotation_deg);
    let y = rotate_vertex([0.0, 1.0, 0.0], rotation_deg);
    let z = rotate_vertex([0.0, 0.0, 1.0], rotation_deg);
    [[x[0], y[0], z[0]], [x[1], y[1], z[1]], [x[2], y[2], z[2]]]
}

fn multiply_matrices(left: Matrix3, right: Matrix3) -> Matrix3 {
    let mut result = [[0.0; 3]; 3];
    for row in 0..3 {
        for column in 0..3 {
            result[row][column] = (0..3)
                .map(|index| left[row][index] * right[index][column])
                .sum();
        }
    }
    result
}

fn normalize_vector(vector: [f32; 3]) -> Result<[f32; 3], EngineError> {
    let length = vector.iter().map(|value| value * value).sum::<f32>().sqrt();
    if !length.is_finite() || length <= 1.0e-6 {
        return Err(EngineError::Parse(
            "Selected face has no usable normal".to_owned(),
        ));
    }
    Ok(vector.map(|value| value / length))
}

fn cross(left: [f32; 3], right: [f32; 3]) -> [f32; 3] {
    [
        left[1] * right[2] - left[2] * right[1],
        left[2] * right[0] - left[0] * right[2],
        left[0] * right[1] - left[1] * right[0],
    ]
}

fn quaternion_between(from: [f32; 3], to: [f32; 3]) -> Result<[f32; 4], EngineError> {
    let from = normalize_vector(from)?;
    let to = normalize_vector(to)?;
    let dot = from
        .iter()
        .zip(to)
        .map(|(left, right)| left * right)
        .sum::<f32>()
        .clamp(-1.0, 1.0);
    if dot >= 1.0 - 1.0e-6 {
        return Ok([1.0, 0.0, 0.0, 0.0]);
    }
    if dot <= -1.0 + 1.0e-6 {
        let basis = if from[0].abs() <= from[1].abs() && from[0].abs() <= from[2].abs() {
            [1.0, 0.0, 0.0]
        } else if from[1].abs() <= from[2].abs() {
            [0.0, 1.0, 0.0]
        } else {
            [0.0, 0.0, 1.0]
        };
        let axis = normalize_vector(cross(from, basis))?;
        return Ok([0.0, axis[0], axis[1], axis[2]]);
    }
    let axis = cross(from, to);
    let quaternion = [1.0 + dot, axis[0], axis[1], axis[2]];
    let length = quaternion
        .iter()
        .map(|value| value * value)
        .sum::<f32>()
        .sqrt();
    Ok(quaternion.map(|value| value / length))
}

fn quaternion_matrix([w, x, y, z]: [f32; 4]) -> Matrix3 {
    [
        [
            1.0 - 2.0 * (y * y + z * z),
            2.0 * (x * y - z * w),
            2.0 * (x * z + y * w),
        ],
        [
            2.0 * (x * y + z * w),
            1.0 - 2.0 * (x * x + z * z),
            2.0 * (y * z - x * w),
        ],
        [
            2.0 * (x * z - y * w),
            2.0 * (y * z + x * w),
            1.0 - 2.0 * (x * x + y * y),
        ],
    ]
}

fn matrix_to_euler_degrees(matrix: Matrix3) -> [f32; 3] {
    let rotation_y = (-matrix[2][0]).clamp(-1.0, 1.0).asin();
    let cosine_y = rotation_y.cos();
    let (rotation_x, rotation_z) = if cosine_y.abs() > 1.0e-5 {
        (
            matrix[2][1].atan2(matrix[2][2]),
            matrix[1][0].atan2(matrix[0][0]),
        )
    } else {
        ((-matrix[1][2]).atan2(matrix[1][1]), 0.0)
    };
    [rotation_x, rotation_y, rotation_z].map(|radians| {
        let normalized = (radians.to_degrees() + 180.0).rem_euclid(360.0) - 180.0;
        if normalized.abs() < 1.0e-5 {
            0.0
        } else {
            normalized
        }
    })
}

fn transformed_face_vertices(
    triangle: [f32; 9],
    transform: &StlTransform,
    rotation_deg: [f32; 3],
) -> [[f32; 3]; 3] {
    let scales = transform.scales();
    let signs = transform
        .mirror
        .map(|mirrored| if mirrored { -1.0 } else { 1.0 });
    let mut vertices = std::array::from_fn(|index| {
        rotate_vertex(
            [
                triangle[index * 3] * scales[0] * signs[0],
                triangle[index * 3 + 1] * scales[1] * signs[1],
                triangle[index * 3 + 2] * scales[2] * signs[2],
            ],
            rotation_deg,
        )
    });
    if transform
        .mirror
        .iter()
        .filter(|&&mirrored| mirrored)
        .count()
        % 2
        == 1
    {
        vertices.swap(1, 2);
    }
    vertices
}

fn lay_on_face(request: &LayOnFaceRequest) -> Result<LayOnFaceResponse, EngineError> {
    let transform = &request.transform;
    if transform
        .rotation_deg
        .iter()
        .chain(transform.scales().iter())
        .any(|value| !value.is_finite())
        || transform
            .scales()
            .iter()
            .any(|scale| !(0.05..=10.0).contains(scale))
        || request
            .triangle
            .iter()
            .any(|value| !value.is_finite() || value.abs() > MAX_STL_COORDINATE_ABS_MM)
    {
        return Err(EngineError::Parse(
            "Selected face transform is invalid".to_owned(),
        ));
    }
    let current_vertices =
        transformed_face_vertices(request.triangle, transform, transform.rotation_deg);
    let current_normal = triangle_normal(current_vertices);
    let alignment = quaternion_between(current_normal, [0.0, 0.0, -1.0])?;
    let next_matrix = multiply_matrices(
        quaternion_matrix(alignment),
        rotation_matrix(transform.rotation_deg),
    );
    let rotation_deg = matrix_to_euler_degrees(next_matrix);
    let next_normal = triangle_normal(transformed_face_vertices(
        request.triangle,
        transform,
        rotation_deg,
    ));
    if next_normal[2] > -0.999 || next_normal[0].abs() > 0.002 || next_normal[1].abs() > 0.002 {
        return Err(EngineError::Parse(
            "Selected face could not be aligned to the bed".to_owned(),
        ));
    }
    Ok(LayOnFaceResponse {
        ok: true,
        rotation_deg,
    })
}

fn write_f32(writer: &mut impl Write, value: f32) -> Result<(), EngineError> {
    writer.write_all(&value.to_le_bytes())?;
    Ok(())
}

fn transform_stl(
    input_path: &str,
    output_path: &str,
    transform: &StlTransform,
) -> Result<StlTransformFrame, EngineError> {
    let input = Path::new(input_path);
    let output = Path::new(output_path);
    if input == output
        || std::fs::canonicalize(input)
            .ok()
            .zip(std::fs::canonicalize(output).ok())
            .is_some_and(|(input, output)| input == output)
    {
        return Err(EngineError::Parse(
            "Input and output STL paths must be different".to_owned(),
        ));
    }
    if !transform.scale.is_finite()
        || transform
            .scales()
            .iter()
            .any(|scale| !scale.is_finite() || !(0.05..=10.0).contains(scale))
    {
        return Err(EngineError::Parse(
            "Axis scales must be between 5% and 1000%".to_owned(),
        ));
    }
    if transform
        .bed_center_mm
        .iter()
        .chain(transform.offset_mm.iter())
        .chain(std::iter::once(&transform.offset_z_mm))
        .chain(transform.rotation_deg.iter())
        .any(|value| !value.is_finite() || value.abs() > MAX_STL_COORDINATE_ABS_MM)
    {
        return Err(EngineError::Parse(
            "Transform contains an invalid value".to_owned(),
        ));
    }

    let mut first_pass_file = open_stl_input(input_path)?;
    let first_pass = stl_io::create_stl_reader(&mut first_pass_file)
        .map_err(|error| EngineError::Parse(error.to_string()))?;
    let mut triangle_count = 0u32;
    let mut min = [f32::INFINITY; 3];
    let mut max = [f32::NEG_INFINITY; 3];
    for triangle in first_pass {
        let triangle = triangle.map_err(|error| EngineError::Parse(error.to_string()))?;
        validate_triangle(&triangle)?;
        let vertices = triangle.vertices.map(|vertex| vertex.0);
        triangle_count = triangle_count
            .checked_add(1)
            .ok_or_else(|| EngineError::Parse("STL contains too many triangles".to_owned()))?;
        for vertex in vertices {
            for axis in 0..3 {
                min[axis] = min[axis].min(vertex[axis]);
                max[axis] = max[axis].max(vertex[axis]);
            }
        }
    }
    if triangle_count == 0 {
        return Err(EngineError::Empty);
    }

    let source_center = [
        (min[0] + max[0]) / 2.0,
        (min[1] + max[1]) / 2.0,
        (min[2] + max[2]) / 2.0,
    ];
    let mut minimum_pass_file = open_stl_input(input_path)?;
    let minimum_pass = stl_io::create_stl_reader(&mut minimum_pass_file)
        .map_err(|error| EngineError::Parse(error.to_string()))?;
    let mut transformed_min_z = f32::INFINITY;
    for triangle in minimum_pass {
        let triangle = triangle.map_err(|error| EngineError::Parse(error.to_string()))?;
        validate_triangle(&triangle)?;
        for vertex in triangle.vertices {
            let local = local_vertex(vertex.0, source_center, transform);
            transformed_min_z =
                transformed_min_z.min(rotate_vertex(local, transform.rotation_deg)[2]);
        }
    }

    if !transformed_min_z.is_finite() {
        return Err(EngineError::Parse(
            "STL transform produced an invalid coordinate".to_owned(),
        ));
    }

    let mut output_pass_file = open_stl_input(input_path)?;
    let output_pass = stl_io::create_stl_reader(&mut output_pass_file)
        .map_err(|error| EngineError::Parse(error.to_string()))?;
    let (output_file, mut temporary) = create_temporary_output(output)?;
    let mut writer = BufWriter::new(output_file);
    writer.write_all(&[0u8; 80])?;
    writer.write_all(&triangle_count.to_le_bytes())?;
    let reverses_winding = transform
        .mirror
        .iter()
        .filter(|mirrored| **mirrored)
        .count()
        % 2
        == 1;
    let mut print_bounds = PrintBounds::empty();
    for triangle in output_pass {
        let triangle = triangle.map_err(|error| EngineError::Parse(error.to_string()))?;
        validate_triangle(&triangle)?;
        let mut vertices = triangle.vertices.map(|vertex| {
            transformed_vertex(vertex.0, source_center, transformed_min_z, transform)
        });
        if reverses_winding {
            vertices.swap(1, 2);
        }
        if vertices.iter().flatten().any(|value| {
            !value.is_finite()
                || value.abs() > MAX_STL_COORDINATE_ABS_MM * transform.maximum_scale().max(1.0)
        }) {
            return Err(EngineError::Parse(
                "STL transform produced an invalid or out-of-range coordinate".to_owned(),
            ));
        }
        for value in triangle_normal(vertices) {
            write_f32(&mut writer, value)?;
        }
        for vertex in vertices {
            print_bounds.include(vertex);
            for value in vertex {
                write_f32(&mut writer, value)?;
            }
        }
        writer.write_all(&0u16.to_le_bytes())?;
    }
    writer.flush()?;
    writer.get_ref().sync_all()?;
    drop(writer);
    std::fs::rename(&temporary.path, output)?;
    temporary.committed = true;
    Ok(StlTransformFrame {
        source_center_mm: source_center,
        transformed_min_z,
        print_bounds,
    })
}

fn transform_stl_group(
    input_paths: &[String],
    output_paths: &[String],
    bounds_mask: Option<&[bool]>,
    transform: &StlTransform,
) -> Result<StlTransformFrame, EngineError> {
    const MAX_GROUP_VOLUMES: usize = 64;
    if input_paths.is_empty()
        || input_paths.len() > MAX_GROUP_VOLUMES
        || input_paths.len() != output_paths.len()
    {
        return Err(EngineError::Parse(
            "STL volume group has an invalid size".to_owned(),
        ));
    }
    let bounds_mask = bounds_mask
        .map(|mask| mask.to_vec())
        .unwrap_or_else(|| vec![true; input_paths.len()]);
    if bounds_mask.len() != input_paths.len() || !bounds_mask.iter().any(|included| *included) {
        return Err(EngineError::Parse(
            "STL volume group has an invalid bounds mask".to_owned(),
        ));
    }
    if output_paths.iter().collect::<HashSet<_>>().len() != output_paths.len() {
        return Err(EngineError::Parse(
            "STL volume group contains duplicate outputs".to_owned(),
        ));
    }
    for (input_path, output_path) in input_paths.iter().zip(output_paths) {
        let input = Path::new(input_path);
        let output = Path::new(output_path);
        if input == output
            || std::fs::canonicalize(input)
                .ok()
                .zip(std::fs::canonicalize(output).ok())
                .is_some_and(|(input, output)| input == output)
        {
            return Err(EngineError::Parse(
                "Input and output STL paths must be different".to_owned(),
            ));
        }
    }
    if !transform.scale.is_finite()
        || transform
            .scales()
            .iter()
            .any(|scale| !scale.is_finite() || !(0.05..=10.0).contains(scale))
    {
        return Err(EngineError::Parse(
            "Axis scales must be between 5% and 1000%".to_owned(),
        ));
    }
    if transform
        .bed_center_mm
        .iter()
        .chain(transform.offset_mm.iter())
        .chain(std::iter::once(&transform.offset_z_mm))
        .chain(transform.rotation_deg.iter())
        .any(|value| !value.is_finite() || value.abs() > MAX_STL_COORDINATE_ABS_MM)
    {
        return Err(EngineError::Parse(
            "Transform contains an invalid value".to_owned(),
        ));
    }

    let mut triangle_counts = Vec::with_capacity(input_paths.len());
    let mut min = [f32::INFINITY; 3];
    let mut max = [f32::NEG_INFINITY; 3];
    for (volume_index, input_path) in input_paths.iter().enumerate() {
        let mut first_pass_file = open_stl_input(input_path)?;
        let first_pass = stl_io::create_stl_reader(&mut first_pass_file)
            .map_err(|error| EngineError::Parse(error.to_string()))?;
        let mut triangle_count = 0u32;
        for triangle in first_pass {
            let triangle = triangle.map_err(|error| EngineError::Parse(error.to_string()))?;
            validate_triangle(&triangle)?;
            triangle_count = triangle_count
                .checked_add(1)
                .ok_or_else(|| EngineError::Parse("STL contains too many triangles".to_owned()))?;
            if bounds_mask[volume_index] {
                for vertex in triangle.vertices.map(|vertex| vertex.0) {
                    for axis in 0..3 {
                        min[axis] = min[axis].min(vertex[axis]);
                        max[axis] = max[axis].max(vertex[axis]);
                    }
                }
            }
        }
        if triangle_count == 0 {
            return Err(EngineError::Empty);
        }
        triangle_counts.push(triangle_count);
    }

    let source_center = [
        (min[0] + max[0]) / 2.0,
        (min[1] + max[1]) / 2.0,
        (min[2] + max[2]) / 2.0,
    ];
    let mut transformed_min_z = f32::INFINITY;
    for (volume_index, input_path) in input_paths.iter().enumerate() {
        if !bounds_mask[volume_index] {
            continue;
        }
        let mut minimum_pass_file = open_stl_input(input_path)?;
        let minimum_pass = stl_io::create_stl_reader(&mut minimum_pass_file)
            .map_err(|error| EngineError::Parse(error.to_string()))?;
        for triangle in minimum_pass {
            let triangle = triangle.map_err(|error| EngineError::Parse(error.to_string()))?;
            validate_triangle(&triangle)?;
            for vertex in triangle.vertices {
                let local = local_vertex(vertex.0, source_center, transform);
                transformed_min_z =
                    transformed_min_z.min(rotate_vertex(local, transform.rotation_deg)[2]);
            }
        }
    }
    if !transformed_min_z.is_finite() {
        return Err(EngineError::Parse(
            "STL transform produced an invalid coordinate".to_owned(),
        ));
    }

    let reverses_winding = transform
        .mirror
        .iter()
        .filter(|mirrored| **mirrored)
        .count()
        % 2
        == 1;
    let mut temporary_outputs = Vec::with_capacity(input_paths.len());
    let mut print_bounds = PrintBounds::empty();
    for (volume_index, ((input_path, output_path), triangle_count)) in input_paths
        .iter()
        .zip(output_paths)
        .zip(triangle_counts)
        .enumerate()
    {
        let output = Path::new(output_path);
        let mut output_pass_file = open_stl_input(input_path)?;
        let output_pass = stl_io::create_stl_reader(&mut output_pass_file)
            .map_err(|error| EngineError::Parse(error.to_string()))?;
        let (output_file, temporary) = create_temporary_output(output)?;
        let mut writer = BufWriter::new(output_file);
        writer.write_all(&[0u8; 80])?;
        writer.write_all(&triangle_count.to_le_bytes())?;
        for triangle in output_pass {
            let triangle = triangle.map_err(|error| EngineError::Parse(error.to_string()))?;
            validate_triangle(&triangle)?;
            let mut vertices = triangle.vertices.map(|vertex| {
                transformed_vertex(vertex.0, source_center, transformed_min_z, transform)
            });
            if reverses_winding {
                vertices.swap(1, 2);
            }
            if vertices.iter().flatten().any(|value| {
                !value.is_finite()
                    || value.abs() > MAX_STL_COORDINATE_ABS_MM * transform.maximum_scale().max(1.0)
            }) {
                return Err(EngineError::Parse(
                    "STL transform produced an invalid or out-of-range coordinate".to_owned(),
                ));
            }
            for value in triangle_normal(vertices) {
                write_f32(&mut writer, value)?;
            }
            for vertex in vertices {
                if bounds_mask[volume_index] {
                    print_bounds.include(vertex);
                }
                for value in vertex {
                    write_f32(&mut writer, value)?;
                }
            }
            writer.write_all(&0u16.to_le_bytes())?;
        }
        writer.flush()?;
        writer.get_ref().sync_all()?;
        drop(writer);
        temporary_outputs.push((temporary, output.to_path_buf()));
    }
    for (mut temporary, output) in temporary_outputs {
        std::fs::rename(&temporary.path, output)?;
        temporary.committed = true;
    }
    Ok(StlTransformFrame {
        source_center_mm: source_center,
        transformed_min_z,
        print_bounds,
    })
}

/// G-code words need no separating space. Do not scan a macro name or a
/// parenthesized comment for axis letters, or interpret X10E2 as 1000 mm.
struct MotionWords<'a>(&'a str);

impl<'a> Iterator for MotionWords<'a> {
    type Item = &'a str;

    fn next(&mut self) -> Option<Self::Item> {
        let word = loop {
            let rest = self.0.trim_ascii_start();
            if !rest.starts_with('(') {
                break rest;
            }
            let mut depth = 0;
            let close = rest.bytes().position(|byte| {
                match byte {
                    b'(' => depth += 1,
                    b')' => depth -= 1,
                    _ => {}
                }
                depth == 0
            })?;
            self.0 = &rest[close + 1..];
        };
        let bytes = word.as_bytes();
        let &axis = bytes.first()?;
        let mut end = 1;
        if axis.is_ascii_alphabetic()
            && matches!(bytes.get(1), Some(b'0'..=b'9' | b'.' | b'+' | b'-'))
        {
            while let Some(&c) = bytes.get(end) {
                if c.is_ascii_digit() || c == b'.' || c == b'-' || c == b'+' {
                    end += 1;
                } else if c == b'e'
                    && axis.eq_ignore_ascii_case(&b'E')
                    && bytes
                        .get(end + 1)
                        .is_some_and(|d| d.is_ascii_digit() || matches!(d, b'+' | b'-'))
                {
                    // Retain tiny E values written in scientific notation.
                    end += 1;
                } else {
                    break;
                }
            }
        } else {
            end = bytes
                .iter()
                .position(|c| c.is_ascii_whitespace() || *c == b'(')
                .unwrap_or(bytes.len());
        }
        let (token, rest) = word.split_at(end);
        self.0 = rest;
        Some(token)
    }
}

#[derive(Default)]
struct GcodeAxes {
    x: Option<f32>,
    y: Option<f32>,
    z: Option<f32>,
    e: Option<f32>,
    i: Option<f32>,
    j: Option<f32>,
    r: Option<f32>,
    f: Option<f32>,
}

fn parse_gcode_axes<'a>(tokens: impl Iterator<Item = &'a str>) -> GcodeAxes {
    let mut axes = GcodeAxes::default();
    let mut seen = 0u8;
    for token in tokens {
        let Some(axis) = token.as_bytes().first().copied() else {
            continue;
        };
        let (slot, bit) = match axis.to_ascii_uppercase() {
            b'X' => (&mut axes.x, 1 << 0),
            b'Y' => (&mut axes.y, 1 << 1),
            b'E' => (&mut axes.e, 1 << 2),
            b'I' => (&mut axes.i, 1 << 3),
            b'J' => (&mut axes.j, 1 << 4),
            b'Z' => (&mut axes.z, 1 << 5),
            b'R' => (&mut axes.r, 1 << 6),
            b'F' => (&mut axes.f, 1 << 7),
            _ => continue,
        };
        if seen & bit != 0 {
            continue;
        }
        seen |= bit;
        *slot = token
            .get(1..)
            .and_then(|value| value.parse().ok())
            .filter(|value: &f32| value.is_finite());
    }
    axes
}

fn parse_preview_tool(opcode: &str) -> Option<usize> {
    let value = opcode.strip_prefix('T')?;
    if value.is_empty() || !value.bytes().all(|byte| byte.is_ascii_digit()) {
        return None;
    }
    value
        .parse::<usize>()
        .ok()
        .filter(|tool| *tool < TOOLPATH_TOOL_COUNT)
}

fn positioned_axis(
    parsed: Option<f32>,
    current: f32,
    origin: f32,
    relative: bool,
    unit_scale: f32,
) -> f32 {
    parsed
        .map(|value| value * unit_scale)
        .map(|value| {
            if relative {
                current + value
            } else {
                origin + value
            }
        })
        .filter(|value| value.is_finite() && value.abs() <= MAX_GCODE_COORDINATE_ABS_MM)
        .unwrap_or(current)
}

struct ArcPreview {
    start: [f32; 2],
    end: [f32; 2],
    center: [f32; 2],
    clockwise: bool,
    z: f32,
}

#[derive(Clone, Copy)]
struct ArcGeometry {
    center: [f32; 2],
    radius: f32,
    start_angle: f32,
    sweep: f32,
}

fn arc_center(
    state: &MotionState,
    axes: &GcodeAxes,
    [next_x, next_y]: [f32; 2],
    clockwise_arc: bool,
) -> Option<[f32; 2]> {
    let (x, y, unit_scale) = (state.x, state.y, state.unit_scale);
    if !state.xy_plane {
        None
    } else if axes.i.is_some() || axes.j.is_some() {
        if state.absolute_arc_center {
            axes.i.zip(axes.j).map(|(i, j)| {
                [
                    state.x_origin + i * unit_scale,
                    state.y_origin + j * unit_scale,
                ]
            })
        } else {
            Some([
                x + axes.i.unwrap_or_default() * unit_scale,
                y + axes.j.unwrap_or_default() * unit_scale,
            ])
        }
    } else {
        axes.r.and_then(|r| {
            radius_arc_center([x, y], [next_x, next_y], r * unit_scale, clockwise_arc)
        })
    }
}

fn arc_geometry(
    start: [f32; 2],
    end: [f32; 2],
    center: [f32; 2],
    clockwise: bool,
) -> Option<ArcGeometry> {
    let radius = ((start[0] - center[0]).powi(2) + (start[1] - center[1]).powi(2)).sqrt();
    if !radius.is_finite() || radius <= 0.000_001 {
        return None;
    }
    let end_radius = ((end[0] - center[0]).powi(2) + (end[1] - center[1]).powi(2)).sqrt();
    if (end_radius - radius).abs() > 0.05f32.max(radius * 0.01) {
        return None;
    }
    let start_angle = (start[1] - center[1]).atan2(start[0] - center[0]);
    let end_angle = (end[1] - center[1]).atan2(end[0] - center[0]);
    let same_endpoint =
        (end[0] - start[0]).abs() < 0.000_01 && (end[1] - start[1]).abs() < 0.000_01;
    let full_turn = std::f32::consts::TAU;
    let mut sweep = end_angle - start_angle;
    if same_endpoint {
        sweep = if clockwise { -full_turn } else { full_turn };
    } else if clockwise {
        if sweep >= 0.0 {
            sweep -= full_turn;
        }
    } else if sweep <= 0.0 {
        sweep += full_turn;
    }
    Some(ArcGeometry {
        center,
        radius,
        start_angle,
        sweep,
    })
}

fn push_arc_preview(
    output: Option<&mut PreviewPathAccumulator>,
    bounds: Option<&mut LayerIndex>,
    layer: usize,
    role: ToolpathRole,
    tool: usize,
    arc: ArcPreview,
) -> bool {
    let ArcPreview {
        start,
        end,
        center,
        clockwise,
        z,
    } = arc;
    let Some(ArcGeometry {
        radius,
        start_angle,
        sweep,
        ..
    }) = arc_geometry(start, end, center, clockwise)
    else {
        return false;
    };
    let full_turn = std::f32::consts::TAU;
    if let Some(index) = bounds {
        // Include true XY extrema even if no tessellated point hits a quadrant.
        for (turn, dx, dy) in [
            (0., radius, 0.),
            (1., 0., radius),
            (2., -radius, 0.),
            (3., 0., -radius),
        ] {
            let angle = turn * std::f32::consts::FRAC_PI_2;
            let delta = if clockwise {
                start_angle - angle
            } else {
                angle - start_angle
            };
            if delta.rem_euclid(full_turn) <= sweep.abs() {
                index.include_xy(layer, [center[0] + dx, center[1] + dy]);
            }
        }
    }
    let Some(preview_paths) = output else {
        return true;
    };
    // Bound chord error instead of using a fixed step length. Tiny circles
    // need enough vertices to avoid collapsing to an out-and-back line.
    let max_step =
        (2.0 * (1.0 - 0.0125 / radius).clamp(-1.0, 1.0).acos()).min(std::f32::consts::FRAC_PI_8);
    let segment_count = ((sweep.abs() / max_step).ceil() as usize).clamp(2, 256);
    let mut previous = start;
    for index in 1..=segment_count {
        let next = if index == segment_count {
            end
        } else {
            let angle = start_angle + sweep * index as f32 / segment_count as f32;
            [
                center[0] + radius * angle.cos(),
                center[1] + radius * angle.sin(),
            ]
        };
        preview_paths.push(
            layer,
            role,
            tool,
            [
                previous[0],
                previous[1],
                next[0],
                next[1],
                z,
                role.code(),
                tool as f32,
            ],
        );
        previous = next;
    }
    true
}

// R-format XY arcs have two candidate centers. A negative R selects the
// longer sweep. An impossible radius is not an instruction to draw a chord.
fn radius_arc_center(
    start: [f32; 2],
    end: [f32; 2],
    radius: f32,
    clockwise: bool,
) -> Option<[f32; 2]> {
    let [x, y] = start.map(f64::from);
    let [end_x, end_y] = end.map(f64::from);
    let dx = end_x - x;
    let dy = end_y - y;
    let chord = dx.hypot(dy);
    let r = f64::from(radius);
    if !r.is_finite()
        || r.abs() > f64::from(MAX_GCODE_COORDINATE_ABS_MM)
        || chord < 1e-6
        || chord > 2.0 * r.abs() + 0.001
        || r == 0.0
    {
        return None;
    }
    let side = if clockwise != radius.is_sign_negative() {
        -1.0
    } else {
        1.0
    };
    let distance = (r * r - 0.25 * chord * chord).max(0.0).sqrt();
    let offset = side * distance / chord;
    Some([
        (x + 0.5 * dx - dy * offset) as f32,
        (y + 0.5 * dy + dx * offset) as f32,
    ])
}

fn preview_gcode(
    path: &str,
    requested_start_layer: usize,
    requested_end_layer: usize,
) -> Result<GcodeLayerPreview, EngineError> {
    let mut file = open_regular_file(path)?;
    let identity = preview_seek::identity(&file.metadata()?);
    let start = requested_start_layer.min(requested_end_layer);
    let end = requested_start_layer.max(requested_end_layer);
    let cached = LayerIndex::lookup(identity, start);
    let mut fresh = LayerIndex::new();
    let mut preview = read_preview_range(&mut file, start, end, cached, &mut fresh, false, None)?;
    // The first request may arrive with an out-of-date restored range. Clamp
    // it to the actual last layer, including its paths, not just its label.
    if cached.is_none() && start >= preview.layer_count {
        preview = read_preview_range(
            &mut file,
            start,
            end,
            fresh.seek(start),
            &mut LayerIndex::new(),
            false,
            None,
        )?;
    }
    if identity != preview_seek::identity(&file.metadata()?)
        || identity != preview_seek::identity(&std::fs::metadata(path)?)
    {
        return Err(EngineError::Parse(
            "G-code changed while building the preview".to_owned(),
        ));
    }
    if cached.is_none() {
        fresh.publish(identity);
    }
    Ok(preview)
}

fn read_preview_range(
    file: &mut File,
    start: usize,
    end: usize,
    cached: Option<(usize, Checkpoint)>,
    fresh: &mut LayerIndex,
    infer_layers: bool,
    mut trace: Option<&mut preview_trace::MotionPage>,
) -> Result<GcodeLayerPreview, EngineError> {
    let mut current_layer = None;
    let mut offset = 0;
    let mut state = MotionState::default();
    let mut start_layer = start;
    let mut end_layer = end;
    if let Some((count, checkpoint)) = cached {
        start_layer = start.min(count - 1);
        end_layer = end.min(count - 1);
        current_layer = Some(checkpoint.layer);
        state = checkpoint.state;
        offset = checkpoint.offset;
        file.seek(SeekFrom::Start(offset))?;
    }
    let buffer_size = if cached.is_some() && start_layer == end_layer {
        32 * 1024
    } else {
        256 * 1024
    };
    let mut reader = BufReader::with_capacity(buffer_size, file);
    if infer_layers {
        state.marker = Some(LayerMarker::DepositedZ);
    }
    let mut heights = preview_seek::Heights::new();
    let mut sequential = false;
    let mut objects = preview_seek::ObjectEvidence::default();
    let mut missing_height = false;
    let mut numbered_layer = None;
    let mut nonplanar_z = None;
    let mut preview_paths = PreviewPathAccumulator {
        surface: (end_layer > start_layer).then(SurfaceGrid::new),
        ..Default::default()
    };
    let mut line_buffer = Vec::with_capacity(256);
    let requested = start_layer..=end_layer;

    loop {
        line_buffer.clear();
        let bytes_read = (&mut reader)
            .take((MAX_TEXT_LINE_BYTES + 1) as u64)
            .read_until(b'\n', &mut line_buffer)?;
        if line_buffer.len() > MAX_TEXT_LINE_BYTES {
            return Err(EngineError::Parse(
                "G-code line exceeds the supported limit".to_owned(),
            ));
        }
        let line = std::str::from_utf8(&line_buffer)
            .map_err(|_| EngineError::Parse("G-code contains invalid UTF-8".to_owned()))?;
        let line = if offset == 0 {
            line.trim_start_matches('\u{feff}')
        } else {
            line
        };
        offset += bytes_read as u64;
        state.line_number = state.line_number.saturating_add(1);
        let trimmed = strip_gcode_line_number(line.trim_ascii());
        let comment = trimmed.strip_prefix(';').map(str::trim_ascii_start);
        let marker = match comment {
            Some("LAYER_CHANGE" | "CHANGE_LAYER") => Some(LayerMarker::Change),
            Some(value) => value
                .strip_prefix("LAYER:")
                .and_then(|value| value.trim_ascii().parse::<i32>().ok())
                .map(|number| {
                    sequential |= number <= 0 && numbered_layer.is_some_and(|last| number <= last);
                    numbered_layer = Some(number);
                    LayerMarker::Numbered
                }),
            _ => None,
        };
        if bytes_read == 0 || marker.is_some() {
            if let Some(marker) = marker {
                // Do not double count a numbered marker injected by a custom
                // layer script into a file already using CHANGE_LAYER.
                if state.marker.is_some_and(|existing| existing != marker) {
                    continue;
                }
                state.marker = Some(marker);
            }
            if let Some(layer) = current_layer {
                heights.complete(requested.contains(&layer))?;
                // Index hits end at the next layer boundary. A cold read must
                // still validate the entire document before indexing it.
                if cached.is_some() && layer == end_layer {
                    break;
                }
            }
            if bytes_read == 0 {
                break;
            }
            nonplanar_z = None;
            preview_paths.break_path();
            let next = current_layer.map_or(0, |layer| layer + 1);
            if next >= MAX_PREVIEW_LAYERS {
                return Err(EngineError::Parse("G-code has too many layers".to_owned()));
            }
            current_layer = Some(next);
            if cached.is_none() {
                fresh.record(next, offset, state);
            }
            continue;
        }
        if let Some(comment) = comment {
            if matches!(
                comment,
                "print_sequence = by object" | "complete_objects = 1"
            ) {
                sequential = true;
            } else if let Some(name) = comment.strip_prefix("printing object ") {
                sequential |= objects.distinct(0, name);
            } else if let Some(name) = comment.strip_prefix("start printing object,") {
                sequential |= objects.distinct(1, name);
            } else if let Some(value) = comment
                .strip_prefix("Z:")
                .or_else(|| comment.strip_prefix("Z_HEIGHT:"))
            {
                if current_layer.is_some()
                    && state.marker != Some(LayerMarker::DepositedZ)
                    && let Ok(parsed) = value.trim_ascii().parse::<f32>()
                    && parsed.is_finite()
                    && parsed.abs() <= MAX_GCODE_COORDINATE_ABS_MM
                {
                    heights.current = Some(parsed);
                }
            } else if comment == "DUCKY_NONPLANAR_BEGIN" {
                nonplanar_z = heights.current;
            } else if comment == "DUCKY_NONPLANAR_END" {
                nonplanar_z = None;
            } else if let Some(value) = comment
                .strip_prefix("TYPE:")
                .or_else(|| comment.strip_prefix("FEATURE:"))
            {
                preview_paths.break_path();
                state.role = ToolpathRole::from_label(value);
            }
            continue;
        }

        let command = trimmed.split([';', '*']).next().unwrap_or_default();
        let mut tokens = MotionWords(command);
        let Some(opcode) = tokens.next() else {
            continue;
        };
        let mut normalized_opcode = [0u8; 8];
        let opcode = if opcode.as_bytes()[0].is_ascii_lowercase()
            && opcode.len() <= normalized_opcode.len()
        {
            let buffer = &mut normalized_opcode[..opcode.len()];
            buffer.copy_from_slice(opcode.as_bytes());
            buffer.make_ascii_uppercase();
            std::str::from_utf8(buffer).unwrap_or_default()
        } else {
            opcode
        };
        if let Some(next_tool) = parse_preview_tool(opcode) {
            if next_tool != state.tool {
                preview_paths.break_path();
                state.tool = next_tool;
            }
            continue;
        }
        let clockwise_arc = matches!(opcode, "G2" | "G02");
        let is_arc = clockwise_arc || matches!(opcode, "G3" | "G03");
        match opcode {
            "EXCLUDE_OBJECT_START" => {
                if let Some(name) = tokens.find_map(|token| token.strip_prefix("NAME=")) {
                    sequential |= objects.distinct(2, name);
                }
                continue;
            }
            "G20" => state.unit_scale = 25.4,
            "G21" => state.unit_scale = 1.0,
            "G28" => state.known_xy = 0,
            "G17" => state.xy_plane = true,
            "G18" | "G19" => state.xy_plane = false,
            "G90.1" => state.absolute_arc_center = true,
            "G91.1" => state.absolute_arc_center = false,
            "G93" | "G95" => {
                state.linear_feed = false;
                state.feed = None;
            }
            "G94" => state.linear_feed = true,
            "G90" => state.relative_positioning = false,
            "G91" => state.relative_positioning = true,
            "M82" => state.relative_extrusion = false,
            "M83" => state.relative_extrusion = true,
            "G92" => {
                let mut parameters = tokens.peekable();
                let reset_all = parameters.peek().is_none();
                let axes = parse_gcode_axes(parameters);
                if let Some(next_x) = axes.x {
                    state.x_origin = state.x - next_x * state.unit_scale;
                }
                if let Some(next_y) = axes.y {
                    state.y_origin = state.y - next_y * state.unit_scale;
                }
                if let Some(next_z) = axes.z {
                    state.z_origin = *state.z.get_or_insert(0.0) - next_z * state.unit_scale;
                }
                if let Some(next_e) = axes.e {
                    state.e = next_e * state.unit_scale;
                }
                // In particular, G92 Z0 must not reset either XY or E.
                if reset_all {
                    state.x_origin = state.x;
                    state.y_origin = state.y;
                    state.z_origin = *state.z.get_or_insert(0.0);
                    state.e = 0.0;
                }
                continue;
            }
            _ => {}
        }
        if !is_arc && !matches!(opcode, "G0" | "G00" | "G1" | "G01") {
            continue;
        }

        let axes = parse_gcode_axes(tokens);
        let (x, y) = (state.x, state.y);
        let unit_scale = state.unit_scale;
        if state.linear_feed
            && let Some(feed) = axes.f
        {
            state.feed = Some(feed * unit_scale / 60.0).filter(|v| v.is_finite() && *v > 0.0);
        }
        let relative_positioning = state.relative_positioning;
        let next_x = positioned_axis(axes.x, x, state.x_origin, relative_positioning, unit_scale);
        let next_y = positioned_axis(axes.y, y, state.y_origin, relative_positioning, unit_scale);
        let known_after = if relative_positioning {
            state.known_xy
        } else {
            state.known_xy | u8::from(axes.x.is_some()) | (u8::from(axes.y.is_some()) << 1)
        };
        let z_before_move = state.z;
        if let Some(z) = axes.z {
            let next_z = if relative_positioning {
                state.z.map(|current| current + z * unit_scale)
            } else {
                Some(state.z_origin + z * unit_scale)
            };
            state.z = next_z.filter(|z| z.is_finite() && z.abs() <= MAX_GCODE_COORDINATE_ABS_MM);
        }
        let next_e = axes.e.map(|value| value * unit_scale);
        let relative_e = relative_positioning || state.relative_extrusion;
        let extruding = next_e.is_some_and(|value| {
            if relative_e {
                value > 0.0
            } else {
                value > state.e
            }
        });
        let motion =
            next_x != x || next_y != y || (is_arc && (axes.i.is_some() || axes.j.is_some()));
        if extruding && motion {
            if state.marker == Some(LayerMarker::DepositedZ) {
                let z = state.z.ok_or_else(|| {
                    EngineError::Parse("G-code extrusion has no known height".to_owned())
                })?;
                // Ignore sub-micron roundoff from relative lift and return moves.
                let tolerance = 0.000_1_f32.max(z.abs() * 2.0 * f32::EPSILON);
                if current_layer.is_none()
                    || heights
                        .current
                        .is_some_and(|last| (z - last).abs() > tolerance)
                {
                    if let Some(layer) = current_layer {
                        heights.complete(requested.contains(&layer))?;
                        if cached.is_some() && layer == end_layer {
                            break;
                        }
                    }
                    let next = current_layer.map_or(0, |layer| layer + 1);
                    if next >= MAX_PREVIEW_LAYERS {
                        return Err(EngineError::Parse("G-code has too many layers".to_owned()));
                    }
                    current_layer = Some(next);
                    preview_paths.break_path();
                    if cached.is_none() {
                        // Replay this entire depositing move, including relative Z.
                        let before = MotionState {
                            line_number: state.line_number.saturating_sub(1),
                            z: z_before_move,
                            ..state
                        };
                        fresh.record(next, offset - bytes_read as u64, before);
                    }
                }
            }
            // Cura numbers layers (including negative raft numbers) without
            // explicit Z tags. Only the first depositing move sets a missing Z.
            // Travel and retract hops do not create layers.
            if current_layer.is_some() && heights.current.is_none() {
                heights.current = state.z;
                missing_height |= state.z.is_none();
            }
            if let Some(layer) = current_layer
                && let Some(nominal_z) = heights.current
            {
                let draw = trace.is_none() && requested.contains(&layer);
                let collect = cached.is_none();
                if collect {
                    fresh.deposit(layer, &state, z_before_move);
                    if state.known_xy == 3 {
                        fresh.include_xy(layer, [x, y]);
                    }
                    if known_after == 3 {
                        fresh.include_xy(layer, [next_x, next_y]);
                    }
                }
                if !draw {
                    preview_paths.break_path();
                }
                let mut segment_z = nominal_z;
                if draw
                    && let (Some(start_z), Some(end_z)) = (nonplanar_z, axes.z)
                    && matches!(opcode, "G1" | "G01")
                    && !relative_positioning
                    && unit_scale == 1.0
                    && end_z.abs() <= MAX_GCODE_COORDINATE_ABS_MM
                {
                    segment_z = (start_z + end_z) * 0.5;
                    nonplanar_z = Some(end_z);
                    heights.min = heights.min.min(end_z);
                    heights.max = heights.max.max(end_z);
                }
                if is_arc && (collect || draw) {
                    let center = arc_center(&state, &axes, [next_x, next_y], clockwise_arc);
                    if !center.is_some_and(|center| {
                        push_arc_preview(
                            draw.then_some(&mut preview_paths),
                            (collect && state.known_xy == 3).then_some(&mut *fresh),
                            layer,
                            state.role,
                            state.tool,
                            ArcPreview {
                                start: [x, y],
                                end: [next_x, next_y],
                                center,
                                clockwise: clockwise_arc,
                                z: nominal_z,
                            },
                        )
                    }) {
                        return Err(EngineError::Parse(
                            "G-code preview has an invalid arc".to_owned(),
                        ));
                    }
                } else if draw {
                    preview_paths.push(
                        layer,
                        state.role,
                        state.tool,
                        [
                            x,
                            y,
                            next_x,
                            next_y,
                            segment_z,
                            state.role.code(),
                            state.tool as f32,
                        ],
                    );
                }
            } else {
                preview_paths.break_path();
            }
        } else if motion {
            preview_paths.break_path();
        }

        if let Some(page) = trace.as_deref_mut()
            && current_layer == Some(start_layer)
            && (motion || state.z != z_before_move || axes.e.is_some())
        {
            let arc = if is_arc {
                arc_center(&state, &axes, [next_x, next_y], clockwise_arc).and_then(|center| {
                    arc_geometry([x, y], [next_x, next_y], center, clockwise_arc)
                })
            } else {
                None
            };
            page.append(
                &state,
                preview_trace::Movement {
                    offset: offset - bytes_read as u64,
                    start_z: z_before_move,
                    end: [next_x, next_y],
                    end_known: known_after == 3,
                    delta: next_e.map_or(0., |next| if relative_e { next } else { next - state.e }),
                    depositing: extruding && motion,
                    opcode: if is_arc {
                        if clockwise_arc { 2 } else { 3 }
                    } else if matches!(opcode, "G0" | "G00") {
                        0
                    } else {
                        1
                    },
                    arc,
                },
            );
        }
        state.x = next_x;
        state.y = next_y;
        state.known_xy = known_after;
        if let Some(next_e) = next_e {
            let updated = if relative_e { state.e + next_e } else { next_e };
            if !updated.is_finite() {
                return Err(EngineError::Parse(
                    "G-code extrusion position is out of range".to_owned(),
                ));
            }
            state.e = updated;
        }
    }
    let scanned = current_layer.map_or(0, |layer| layer + 1);
    let layer_count = cached.map_or(scanned, |(count, _)| count);
    if layer_count == 0 && !infer_layers && cached.is_none() {
        // Only unlabelled files need a second cold pass. Starting inference on
        // the first prime line would add spurious layers to normal sliced jobs.
        let source = reader.into_inner();
        source.rewind()?;
        return read_preview_range(source, start, end, None, fresh, true, trace);
    }
    if missing_height || (heights.reset && cached.is_none() && !sequential) {
        return Err(EngineError::Parse(
            "G-code preview has invalid layer heights".to_owned(),
        ));
    }
    if layer_count == 0 || (cached.is_some() && scanned <= end_layer) {
        return Err(EngineError::Parse(
            "G-code preview is missing layers".to_owned(),
        ));
    }
    let last = layer_count - 1;
    let surface = preview_paths
        .surface
        .take()
        .filter(|_| end_layer.min(last) > start_layer.min(last))
        .and_then(SurfaceGrid::finish);
    let completed_paths = preview_paths.finish();
    Ok(GcodeLayerPreview {
        start_layer: start_layer.min(last),
        end_layer: end_layer.min(last),
        layer_count,
        min_z_mm: heights.min,
        max_z_mm: heights.max,
        layer_z_values: heights.values,
        segments: completed_paths.segments,
        paths: completed_paths.paths,
        surface,
    })
}

fn strip_gcode_line_number(line: &str) -> &str {
    let bytes = line.as_bytes();
    if !matches!(bytes.first(), Some(b'N' | b'n')) {
        return line;
    }
    let mut end = 1usize;
    while end < bytes.len() && bytes[end].is_ascii_digit() {
        end += 1;
    }
    if end == 1 || end >= bytes.len() || !bytes[end].is_ascii_whitespace() {
        return line;
    }
    line[end..].trim_ascii_start()
}

fn write_preview_payload(
    preview: GcodeLayerPreview,
    output: &mut [f32],
) -> Result<usize, EngineError> {
    if preview.layer_count > MAX_PREVIEW_LAYERS
        || preview.layer_z_values.len() != preview.end_layer - preview.start_layer + 1
        || preview.segments.len() > MAX_PREVIEW_SEGMENTS
        || preview.paths.len() > preview.segments.len()
    {
        return Err(EngineError::Parse(
            "G-code preview exceeds the supported limit".to_owned(),
        ));
    }
    if !preview.min_z_mm.is_finite()
        || !preview.max_z_mm.is_finite()
        || preview.min_z_mm > preview.max_z_mm
        || preview.min_z_mm.abs() > MAX_GCODE_COORDINATE_ABS_MM
        || preview.max_z_mm.abs() > MAX_GCODE_COORDINATE_ABS_MM
    {
        return Err(EngineError::Parse(
            "G-code preview has invalid height metadata".to_owned(),
        ));
    }
    if preview
        .layer_z_values
        .iter()
        .any(|value| !value.is_finite() || !(preview.min_z_mm..=preview.max_z_mm).contains(value))
    {
        return Err(EngineError::Parse(
            "G-code preview has invalid layer heights".to_owned(),
        ));
    }
    let mut role_segment_counts = [0usize; ToolpathRole::COUNT];
    let mut previous_end = 0usize;
    for path in &preview.paths {
        if path.start != previous_end
            || path.start >= path.end_exclusive
            || path.end_exclusive > preview.segments.len()
        {
            return Err(EngineError::Parse(
                "G-code preview has invalid path ranges".to_owned(),
            ));
        }
        let path_tool = preview.segments[path.start][6];
        if !path_tool.is_finite()
            || path_tool.fract() != 0.0
            || !(0.0..TOOLPATH_TOOL_COUNT as f32).contains(&path_tool)
        {
            return Err(EngineError::Parse(
                "G-code preview has invalid tool metadata".to_owned(),
            ));
        }
        for segment in &preview.segments[path.start..path.end_exclusive] {
            if segment[..5]
                .iter()
                .any(|value| !value.is_finite() || value.abs() > MAX_GCODE_COORDINATE_ABS_MM)
                || segment[5] != path.role.code()
                || segment[6] != path_tool
            {
                return Err(EngineError::Parse(
                    "G-code preview has invalid path geometry".to_owned(),
                ));
            }
        }
        role_segment_counts[path.role as usize] += path.end_exclusive - path.start;
        previous_end = path.end_exclusive;
    }
    if previous_end != preview.segments.len() {
        return Err(EngineError::Parse(
            "G-code preview paths do not cover every segment".to_owned(),
        ));
    }
    // Optional tail after path ranges. The fixed header and layer/line offsets stay unchanged.
    let surface_floats = if let Some(surface) = &preview.surface {
        if !(1..=MAX_SURFACE_POINTS).contains(&surface.points.len())
            || !(0.35..=11.2).contains(&surface.pitch)
            || surface.points.iter().any(|p| {
                p[..3]
                    .iter()
                    .any(|v| !v.is_finite() || v.abs() > MAX_GCODE_COORDINATE_ABS_MM)
                    || p[3].fract() != 0.0
                    || !(0.0..ToolpathRole::COUNT as f32).contains(&p[3])
                    || p[4].fract() != 0.0
                    || !(0.0..TOOLPATH_TOOL_COUNT as f32).contains(&p[4])
                    || !(0.45..=1.15).contains(&p[5])
            })
        {
            return Err(EngineError::Parse(
                "Invalid G-code preview surface".to_owned(),
            ));
        }
        1 + surface.points.len() * SURFACE_POINT_FLOATS
    } else {
        0
    };
    let payload_floats = preview
        .segments
        .len()
        .checked_mul(TOOLPATH_SEGMENT_FLOATS)
        .and_then(|count| {
            preview
                .paths
                .len()
                .checked_mul(PREVIEW_PATH_FLOATS)
                .and_then(|path_floats| count.checked_add(path_floats))
        })
        .and_then(|count| count.checked_add(preview.layer_z_values.len()))
        .and_then(|count| count.checked_add(PREVIEW_HEADER_FLOATS))
        .and_then(|count| count.checked_add(surface_floats))
        .ok_or_else(|| EngineError::Parse("G-code preview size overflow".to_owned()))?;
    if output.len() < payload_floats {
        return Err(EngineError::Parse(
            "G-code preview direct buffer is too small".to_owned(),
        ));
    }
    let mut write_index = 0usize;
    let header = [
        PREVIEW_PAYLOAD_MAGIC,
        PREVIEW_PAYLOAD_VERSION,
        preview.start_layer as f32,
        preview.end_layer as f32,
        preview.layer_count as f32,
        preview.min_z_mm,
        preview.max_z_mm,
        preview.segments.len() as f32,
        preview.paths.len() as f32,
        preview.layer_z_values.len() as f32,
    ];
    output[write_index..write_index + header.len()].copy_from_slice(&header);
    write_index += header.len();
    let role_counts = role_segment_counts.map(|count| count as f32);
    output[write_index..write_index + role_counts.len()].copy_from_slice(&role_counts);
    write_index += role_counts.len();
    output[write_index..write_index + preview.layer_z_values.len()]
        .copy_from_slice(&preview.layer_z_values);
    write_index += preview.layer_z_values.len();
    for segment in &preview.segments {
        output[write_index..write_index + segment.len()].copy_from_slice(segment);
        write_index += segment.len();
    }
    for path in preview.paths {
        output[write_index] = path.end_exclusive as f32;
        write_index += PREVIEW_PATH_FLOATS;
    }
    if let Some(surface) = preview.surface {
        output[write_index] = surface.pitch;
        write_index += 1;
        for point in surface.points {
            output[write_index..write_index + SURFACE_POINT_FLOATS].copy_from_slice(&point);
            write_index += SURFACE_POINT_FLOATS;
        }
    }
    debug_assert_eq!(write_index, payload_floats);
    Ok(write_index)
}

fn make_java_string(env: &mut Env<'_>, value: &str) -> jni::errors::Result<jstring> {
    env.new_string(value).map(JString::into_raw)
}

fn guarded_json<T, F>(operation: F) -> String
where
    T: Serialize,
    F: FnOnce() -> Result<T, EngineError>,
{
    catch_unwind(AssertUnwindSafe(|| match operation() {
        Ok(value) => serde_json::to_string(&value),
        Err(error) => {
            let message = error.to_string();
            serde_json::to_string(&ErrorResponse {
                ok: false,
                error: &message,
            })
        }
    }))
    .ok()
    .and_then(Result::ok)
    .unwrap_or_else(|| INTERNAL_ERROR_JSON.to_owned())
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_version<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> jstring {
    env.with_env(|env| {
        let version = catch_unwind(AssertUnwindSafe(core_version_text))
            .unwrap_or_else(|_| "DuckySlicer native bridge unavailable".to_owned());
        make_java_string(env, &version)
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_vulkanCapabilities<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
) -> jstring {
    env.with_env(|env| {
        let response = catch_unwind(AssertUnwindSafe(|| serde_json::to_string(&probe_vulkan())))
            .ok()
            .and_then(Result::ok)
            .unwrap_or_else(|| INTERNAL_ERROR_JSON.to_owned());
        make_java_string(env, &response)
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_checkMesh<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    destination: JString<'local>,
    triangles: jint,
) -> jstring {
    env.with_env(|env| {
        let response = guarded_json(|| {
            let input = path
                .try_to_string(env)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            let output = destination
                .try_to_string(env)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            mesh_audit::run(&input, &output, triangles.max(0) as usize)
        });
        make_java_string(env, &response)
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_inspectStlPayload<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
) -> jfloatArray {
    env.with_env(|env| -> Result<jfloatArray, EngineError> {
        let payload = catch_unwind(AssertUnwindSafe(|| {
            let path = path.try_to_string(env).map_err(|error| {
                EngineError::Parse(format!("Unable to read file path: {error}"))
            })?;
            model_preview_payload(inspect_stl(&path)?)
        }))
        .ok()
        .and_then(Result::ok)
        .ok_or_else(|| EngineError::Parse("Unable to inspect STL payload".to_owned()))?;
        let output = env.new_float_array(payload.len())?;
        output.set_region(env, 0, &payload)?;
        Ok(output.into_raw())
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_transformStl<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    input_path: JString<'local>,
    output_path: JString<'local>,
    transform_json: JString<'local>,
) -> jstring {
    env.with_env(|env| {
        let response = guarded_json(|| {
            let read_string = |env: &mut Env<'_>, value: &JString<'_>| {
                value
                    .try_to_string(env)
                    .map_err(|error| EngineError::Parse(error.to_string()))
            };
            let input_path = read_string(env, &input_path)?;
            let output_path = read_string(env, &output_path)?;
            let transform_json = read_string(env, &transform_json)?;
            let transform: StlTransform = serde_json::from_str(&transform_json)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            let frame = transform_stl(&input_path, &output_path, &transform)?;
            Ok(StlTransformResponse { ok: true, frame })
        });
        make_java_string(env, &response)
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_transformStlGroup<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    request_json: JString<'local>,
) -> jstring {
    env.with_env(|env| {
        let response = guarded_json(|| {
            let request_json = request_json
                .try_to_string(env)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            let request: StlGroupTransformRequest = serde_json::from_str(&request_json)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            let frame = transform_stl_group(
                &request.input_paths,
                &request.output_paths,
                request.bounds_mask.as_deref(),
                &request.transform,
            )?;
            Ok(StlTransformResponse { ok: true, frame })
        });
        make_java_string(env, &response)
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_selectConnectedFacets<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    request_json: JString<'local>,
) -> jstring {
    env.with_env(|env| {
        let response = guarded_json(|| {
            let raw = request_json
                .try_to_string(env)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            let request: facet_fill::Request = serde_json::from_str(&raw)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            facet_fill::select(&request)
        });
        make_java_string(env, &response)
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_layOnFace<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    request_json: JString<'local>,
) -> jstring {
    env.with_env(|env| {
        let response = guarded_json(|| {
            let request_json = request_json
                .try_to_string(env)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            let request: LayOnFaceRequest = serde_json::from_str(&request_json)
                .map_err(|error| EngineError::Parse(error.to_string()))?;
            lay_on_face(&request)
        });
        make_java_string(env, &response)
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_previewLayerActivity<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
) -> jintArray {
    env.with_env(|env| -> Result<jintArray, EngineError> {
        let path = path
            .try_to_string(env)
            .map_err(|error| EngineError::Parse(format!("Unable to read file path: {error}")))?;
        let Ok(Some(payload)) = catch_unwind(AssertUnwindSafe(|| {
            let identity = std::fs::metadata(path)
                .ok()
                .as_ref()
                .and_then(preview_seek::identity);
            LayerIndex::activity(identity)
        })) else {
            return Ok(std::ptr::null_mut());
        };
        let output = env.new_int_array(payload.len())?;
        output.set_region(env, 0, &payload)?;
        Ok(output.into_raw())
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_previewLayerMoves<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    layer: jint,
    from: jint,
) -> jintArray {
    env.with_env(|env| -> Result<jintArray, EngineError> {
        let path = path
            .try_to_string(env)
            .map_err(|error| EngineError::Parse(format!("Unable to read file path: {error}")))?;
        let Ok(Ok(payload)) = catch_unwind(AssertUnwindSafe(|| {
            preview_trace::read(&path, layer.max(0) as usize, from.max(0) as usize)
        })) else {
            return Ok(std::ptr::null_mut());
        };
        let output = env.new_int_array(payload.len())?;
        output.set_region(env, 0, &payload)?;
        Ok(output.into_raw())
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_previewGcodeRangeInto<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    path: JString<'local>,
    start_layer: jint,
    end_layer: jint,
    output: JByteBuffer<'local>,
) -> jint {
    env.with_env(|env| -> Result<jint, EngineError> {
        let result = catch_unwind(AssertUnwindSafe(|| {
            let output_capacity = env.get_direct_buffer_capacity(&output)?;
            if output_capacity % std::mem::size_of::<f32>() != 0 {
                return Err(EngineError::Parse(
                    "G-code preview direct buffer has invalid alignment".to_owned(),
                ));
            }
            let output_address = env.get_direct_buffer_address(&output)?;
            if output_address.align_offset(std::mem::align_of::<f32>()) != 0 {
                return Err(EngineError::Parse(
                    "G-code preview direct buffer has invalid alignment".to_owned(),
                ));
            }
            let float_capacity = output_capacity / std::mem::size_of::<f32>();
            if !(PREVIEW_HEADER_FLOATS..=PREVIEW_MAX_PAYLOAD_FLOATS).contains(&float_capacity) {
                return Err(EngineError::Parse(
                    "G-code preview direct buffer is outside its bound".to_owned(),
                ));
            }
            // SAFETY: JNI keeps the direct ByteBuffer alive for this call, its byte capacity and
            // f32 alignment are checked above, and no other Rust reference aliases this output.
            let output_floats = unsafe {
                std::slice::from_raw_parts_mut(output_address.cast::<f32>(), float_capacity)
            };
            let path = path.try_to_string(env).map_err(|error| {
                EngineError::Parse(format!("Unable to read file path: {error}"))
            })?;
            let preview = preview_gcode(
                &path,
                start_layer.max(0) as usize,
                end_layer.max(0) as usize,
            )?;
            let used = write_preview_payload(preview, output_floats)?;
            jint::try_from(used)
                .map_err(|_| EngineError::Parse("G-code preview size overflow".to_owned()))
        }))
        .ok()
        .and_then(Result::ok)
        .unwrap_or(-1);
        Ok(result)
    })
    .resolve::<LogErrorAndDefault>()
}

#[unsafe(no_mangle)]
pub extern "system" fn Java_com_ashcastle_duckyslicer_NativeEngine_packToolpathGeometry<'local>(
    mut env: EnvUnowned<'local>,
    _class: JClass<'local>,
    segments: JFloatArray<'local>,
    path_starts: JIntArray<'local>,
    path_ends_exclusive: JIntArray<'local>,
    bed_origin_x: jfloat,
    bed_origin_y: jfloat,
    min_z_mm: jfloat,
    max_z_mm: jfloat,
    opacity: jfloat,
    depth_contrast: jfloat,
    filament_colors: JIntArray<'local>,
    color_by_filament: jboolean,
    reverse_for_early_z: jboolean,
    render_as_lines: jboolean,
    output: JByteBuffer<'local>,
) -> jint {
    env.with_env(|env| -> Result<jint, EngineError> {
        let result = catch_unwind(AssertUnwindSafe(|| {
            let segment_float_count = segments.len(env)?;
            let path_count = path_starts.len(env)?;
            let path_end_count = path_ends_exclusive.len(env)?;
            let filament_color_count = filament_colors.len(env)?;
            if segment_float_count > MAX_PREVIEW_SEGMENTS * TOOLPATH_SEGMENT_FLOATS
                || path_count > MAX_PREVIEW_SEGMENTS
                || path_end_count != path_count
                || filament_color_count != TOOLPATH_TOOL_COUNT
            {
                return Err(EngineError::Parse(
                    "Toolpath JNI payload exceeds its bound".to_owned(),
                ));
            }
            let mut segment_values = vec![0.0f32; segment_float_count];
            let mut path_start_values = vec![0i32; path_count];
            let mut path_end_values = vec![0i32; path_count];
            let mut filament_color_values = vec![0i32; filament_color_count];
            segments.get_region(env, 0, &mut segment_values)?;
            path_starts.get_region(env, 0, &mut path_start_values)?;
            path_ends_exclusive.get_region(env, 0, &mut path_end_values)?;
            filament_colors.get_region(env, 0, &mut filament_color_values)?;
            let output_capacity = env.get_direct_buffer_capacity(&output)?;
            let output_address = env.get_direct_buffer_address(&output)?;
            let mut written = 0usize;
            write_toolpath_geometry(
                ToolpathPackingRequest {
                    segments: &segment_values,
                    path_starts: &path_start_values,
                    path_ends_exclusive: &path_end_values,
                    bed_origin_x,
                    bed_origin_y,
                    min_z_mm,
                    max_z_mm,
                    opacity,
                    depth_contrast,
                    filament_colors: &filament_color_values,
                    color_by_filament,
                    reverse_for_early_z,
                    render_as_lines,
                },
                |record| {
                    let bytes = std::mem::size_of_val(record);
                    if output_capacity - written < bytes {
                        return Err(EngineError::Parse(
                            "Toolpath direct buffer is too small".to_owned(),
                        ));
                    }
                    // SAFETY: JNI retains this direct ByteBuffer for the entire call.
                    // Each fixed-size stack record is disjoint from the destination.
                    // The remaining-byte check above bounds both add and the write,
                    // including for ByteBuffer slices without float alignment.
                    unsafe {
                        std::ptr::copy_nonoverlapping(
                            record.as_ptr().cast::<u8>(),
                            output_address.add(written),
                            bytes,
                        );
                    }
                    written += bytes;
                    Ok(())
                },
            )?;
            Ok::<jint, EngineError>(
                (written / std::mem::size_of::<[f32; PACKED_TOOLPATH_FLOATS]>()) as jint,
            )
        }))
        .ok()
        .and_then(Result::ok)
        .unwrap_or(-1);
        Ok(result)
    })
    .resolve::<LogErrorAndDefault>()
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn pack_toolpath_geometry(
        request: ToolpathPackingRequest<'_>,
    ) -> Result<Vec<f32>, EngineError> {
        let mut output = Vec::new();
        write_toolpath_geometry(request, |record| {
            output.extend_from_slice(record);
            Ok(())
        })?;
        Ok(output)
    }

    const TEST_FILAMENT_COLORS: [i32; TOOLPATH_TOOL_COUNT] = [
        0xF6C945, 0x44D7FF, 0xFF62D0, 0x5EE6A8, 0xFF6B6B, 0xA78BFA, 0xFF9F43, 0xE7E7E2, 0x78D6C6,
        0xE99873, 0x8FB8FF, 0xD6A6E8, 0xA8D477, 0xFFB86B, 0xB8B8B2, 0xFFFFFF,
    ];

    fn preview_payload(preview: GcodeLayerPreview) -> Result<Vec<f32>, EngineError> {
        let mut payload = vec![0.0; PREVIEW_MAX_PAYLOAD_FLOATS];
        let used = write_preview_payload(preview, &mut payload)?;
        payload.truncate(used);
        Ok(payload)
    }

    #[test]
    fn gcode_axes_are_parsed_once_without_accepting_duplicate_or_non_finite_values() {
        let axes = parse_gcode_axes("X1.25 Y-2 E3e-2 I0.5 J-0.25 F9000".split_ascii_whitespace());
        assert_eq!(axes.x, Some(1.25));
        assert_eq!(axes.y, Some(-2.0));
        assert_eq!(axes.e, Some(0.03));
        assert_eq!(axes.i, Some(0.5));
        assert_eq!(axes.j, Some(-0.25));

        let duplicates = parse_gcode_axes("Xbad X7 YNaN Y8".split_ascii_whitespace());
        assert_eq!(duplicates.x, None);
        assert_eq!(duplicates.y, None);
    }

    #[test]
    fn gcode_line_numbers_are_removed_before_preview_parsing() {
        assert_eq!(strip_gcode_line_number("N1 G1 X10 E1"), "G1 X10 E1");
        assert_eq!(
            strip_gcode_line_number("n42 ;LAYER_CHANGE"),
            ";LAYER_CHANGE"
        );
        assert_eq!(strip_gcode_line_number("N G1 X10"), "N G1 X10");
        assert_eq!(strip_gcode_line_number("N12G1 X10"), "N12G1 X10");
    }

    #[derive(Serialize)]
    struct SuccessResponse {
        ok: bool,
    }

    fn deterministic_mutation(seed: &[u8], case: usize) -> Vec<u8> {
        let mut state = (case as u64 + 1).wrapping_mul(0x9E37_79B9_7F4A_7C15);
        let mut next = || {
            state ^= state << 13;
            state ^= state >> 7;
            state ^= state << 17;
            state
        };
        let mut mutated = seed.to_vec();
        match case % 5 {
            0 => mutated.truncate((next() as usize) % (mutated.len() + 1)),
            1 => {
                if !mutated.is_empty() {
                    let index = (next() as usize) % mutated.len();
                    mutated[index] ^= (next() as u8) | 1;
                }
            }
            2 => {
                let index = (next() as usize) % (mutated.len() + 1);
                let count = (next() as usize % 16) + 1;
                let inserted = (0..count).map(|_| next() as u8);
                mutated.splice(index..index, inserted);
            }
            3 => {
                if !mutated.is_empty() {
                    let start = (next() as usize) % mutated.len();
                    let count = ((next() as usize % 16) + 1).min(mutated.len() - start);
                    for byte in &mut mutated[start..start + count] {
                        *byte = next() as u8;
                    }
                }
            }
            4 => {
                let count = (next() as usize % 32) + 1;
                mutated.extend((0..count).map(|_| next() as u8));
            }
            _ => unreachable!(),
        }
        mutated
    }

    fn binary_triangle_stl() -> Vec<u8> {
        let mut bytes = vec![0u8; 80];
        bytes.extend_from_slice(&1u32.to_le_bytes());
        for value in [
            0.0f32, 0.0, 1.0, // normal
            0.0, 0.0, 0.0, // vertex 1
            1.0, 0.0, 0.0, // vertex 2
            0.0, 1.0, 0.0, // vertex 3
        ] {
            bytes.extend_from_slice(&value.to_le_bytes());
        }
        bytes.extend_from_slice(&0u16.to_le_bytes());
        bytes
    }

    #[test]
    fn model_preview_payload_is_versioned_bounded_and_contiguous() {
        let payload = model_preview_payload(StlInspection {
            triangles: 5,
            min_mm: [-10.0, -20.0, -30.0],
            max_mm: [10.0, 10.0, 10.0],
            preview_triangles: vec![
                [-10.0, -20.0, -30.0, 10.0, -20.0, -30.0, 10.0, 10.0, -30.0],
                [-10.0, -20.0, 10.0, 10.0, 10.0, 10.0, -10.0, 10.0, 10.0],
            ],
            preview_triangle_indices: vec![0, 4],
            detail_preview_triangles: vec![
                [-10.0, -20.0, -30.0, 10.0, -20.0, -30.0, 10.0, 10.0, -30.0],
                [-10.0, -20.0, 10.0, 10.0, 10.0, 10.0, -10.0, 10.0, 10.0],
            ],
            coarse_preview_triangles: vec![[
                -10.0, -20.0, -30.0, 10.0, -20.0, -30.0, 10.0, 10.0, -30.0,
            ]],
        })
        .expect("encode model preview payload");

        assert_eq!(payload.len(), MODEL_PREVIEW_HEADER_FLOATS + 20 + 18 + 9);
        assert_eq!(payload[0], MODEL_PREVIEW_PAYLOAD_MAGIC);
        assert_eq!(payload[1], MODEL_PREVIEW_PAYLOAD_VERSION);
        assert_eq!(payload[2], 5.0);
        assert_eq!(&payload[3..9], &[-10.0, -20.0, -30.0, 10.0, 10.0, 10.0]);
        assert_eq!(payload[9], 2.0);
        assert_eq!(payload[10], 2.0);
        assert_eq!(payload[11], 1.0);
        assert_eq!(&payload[30..32], &[0.0, 4.0]);
        assert_eq!(&payload[32..41], &payload[12..21]);
        assert_eq!(&payload[50..59], &payload[12..21]);
    }

    #[test]
    fn model_preview_payload_rejects_inconsistent_source_mapping() {
        let result = model_preview_payload(StlInspection {
            triangles: 1,
            min_mm: [0.0, 0.0, 0.0],
            max_mm: [1.0, 1.0, 0.0],
            preview_triangles: vec![[0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0]],
            preview_triangle_indices: Vec::new(),
            detail_preview_triangles: Vec::new(),
            coarse_preview_triangles: Vec::new(),
        });

        assert!(matches!(result, Err(EngineError::Parse(_))));
    }

    #[test]
    fn host_vulkan_probe_never_enables_android_acceleration() {
        let capabilities = probe_vulkan();

        assert!(!capabilities.auto_enabled);
        assert!(!capabilities.auto_candidate);
        assert_eq!(capabilities.reason, "not_android");
    }

    #[test]
    fn native_text_never_reads_past_a_fixed_native_buffer() {
        let terminated = [b'D' as c_char, b'u' as c_char, 0, b'x' as c_char];
        let unterminated = [
            b'D' as c_char,
            b'u' as c_char,
            b'c' as c_char,
            b'k' as c_char,
        ];

        assert_eq!(native_text(&terminated), "Du");
        assert_eq!(native_text(&unterminated), "Duck");
        assert_eq!(native_text(&[]), "");
    }

    #[test]
    fn core_version_uses_a_bounded_c_abi_buffer() {
        assert_eq!(
            core_version_text(),
            "DuckySlicer native bridge (Android ARM64 runtime)",
        );
    }

    #[test]
    fn vulkan_capabilities_c_abi_layout_is_stable() {
        assert_eq!(std::mem::size_of::<VulkanCapabilitiesNative>(), 424);
        assert_eq!(
            std::mem::offset_of!(VulkanCapabilitiesNative, compute_queue_family),
            28,
        );
        assert_eq!(
            std::mem::offset_of!(VulkanCapabilitiesNative, api_available),
            32,
        );
        assert_eq!(
            std::mem::offset_of!(VulkanCapabilitiesNative, device_name),
            38,
        );
        assert_eq!(std::mem::offset_of!(VulkanCapabilitiesNative, reason), 294);
    }

    #[test]
    fn missing_stl_is_reported_without_panicking() {
        let result = inspect_stl("/definitely/missing/duckyslicer.stl");
        assert!(matches!(result, Err(EngineError::Open(_))));
    }

    #[test]
    fn json_boundary_converts_unexpected_panics_to_a_safe_error() {
        let response = guarded_json::<SuccessResponse, _>(|| panic!("simulated parser defect"));
        assert_eq!(response, INTERNAL_ERROR_JSON);
    }

    #[test]
    fn toolpath_packing_preserves_ranges_layout_and_reverse_order() {
        let segments = [
            10.0, 20.0, 30.0, 20.0, 0.2, 0.0, 0.0, // outer wall, tool 0
            30.0, 20.0, 30.0, 40.0, 0.4, 1.0, 1.0, // inner wall, tool 1
        ];
        let path_starts = [0, 1];
        let path_ends = [1, 2];
        let pack = |reverse_for_early_z, render_as_lines| {
            pack_toolpath_geometry(ToolpathPackingRequest {
                segments: &segments,
                path_starts: &path_starts,
                path_ends_exclusive: &path_ends,
                bed_origin_x: 10.0,
                bed_origin_y: 20.0,
                min_z_mm: 0.2,
                max_z_mm: 0.4,
                opacity: 0.92,
                depth_contrast: 0.0,
                filament_colors: &TEST_FILAMENT_COLORS,
                color_by_filament: false,
                reverse_for_early_z,
                render_as_lines,
            })
            .expect("pack bounded toolpaths")
        };

        let instances = pack(false, false);
        assert_eq!(instances.len(), 2 * PACKED_TOOLPATH_FLOATS);
        assert_eq!(&instances[..7], &[0.0, 0.0, 0.224, 20.0, 0.0, 0.224, 0.26]);
        assert_eq!(
            instances[7].to_bits(),
            packed_toolpath_color(1.0, 0.812, 0.251, 0.92).to_bits(),
        );

        let lines = pack(true, true);
        assert_eq!(&lines[..3], &[20.0, 0.0, 0.424]);
        assert_eq!(&lines[4..7], &[20.0, 20.0, 0.424]);
        assert_eq!(lines[3].to_bits(), lines[7].to_bits());
        assert_eq!(&lines[8..11], &[0.0, 0.0, 0.224]);
    }

    #[test]
    fn toolpath_packing_can_color_the_same_feature_by_filament() {
        let segments = [
            0.0, 0.0, 10.0, 0.0, 0.2, 0.0, 0.0, 10.0, 0.0, 20.0, 0.0, 0.2, 0.0, 1.0,
        ];
        let pack = |color_by_filament| {
            pack_toolpath_geometry(ToolpathPackingRequest {
                segments: &segments,
                path_starts: &[0, 1],
                path_ends_exclusive: &[1, 2],
                bed_origin_x: 0.0,
                bed_origin_y: 0.0,
                min_z_mm: 0.2,
                max_z_mm: 0.2,
                opacity: 1.0,
                depth_contrast: 0.0,
                filament_colors: &TEST_FILAMENT_COLORS,
                color_by_filament,
                reverse_for_early_z: false,
                render_as_lines: false,
            })
            .expect("pack toolpath colors")
        };

        let feature = pack(false);
        assert_eq!(feature[7].to_bits(), feature[15].to_bits());
        let filament = pack(true);
        assert_ne!(filament[7].to_bits(), filament[15].to_bits());
    }

    #[test]
    fn toolpath_packing_rejects_overlapping_or_out_of_bounds_ranges() {
        let segments = [0.0, 0.0, 1.0, 0.0, 0.2, 0.0, 0.0];
        for (starts, ends) in [(vec![0, 0], vec![1, 1]), (vec![0], vec![2])] {
            let result = pack_toolpath_geometry(ToolpathPackingRequest {
                segments: &segments,
                path_starts: &starts,
                path_ends_exclusive: &ends,
                bed_origin_x: 0.0,
                bed_origin_y: 0.0,
                min_z_mm: 0.2,
                max_z_mm: 0.2,
                opacity: 1.0,
                depth_contrast: 0.0,
                filament_colors: &TEST_FILAMENT_COLORS,
                color_by_filament: false,
                reverse_for_early_z: false,
                render_as_lines: false,
            });
            assert!(matches!(result, Err(EngineError::Parse(_))));
        }
    }

    #[test]
    fn toolpath_packing_rejects_invalid_visual_parameters() {
        let segments = [0.0, 0.0, 1.0, 0.0, 0.2, 0.0, 0.0];
        for (opacity, depth_contrast) in [(f32::NAN, 0.5), (1.1, 0.5), (0.5, -0.1)] {
            let result = pack_toolpath_geometry(ToolpathPackingRequest {
                segments: &segments,
                path_starts: &[0],
                path_ends_exclusive: &[1],
                bed_origin_x: 0.0,
                bed_origin_y: 0.0,
                min_z_mm: 0.2,
                max_z_mm: 0.2,
                opacity,
                depth_contrast,
                filament_colors: &TEST_FILAMENT_COLORS,
                color_by_filament: false,
                reverse_for_early_z: false,
                render_as_lines: false,
            });
            assert!(matches!(result, Err(EngineError::Parse(_))));
        }
    }

    #[test]
    fn stl_inspection_streams_large_meshes_into_a_bounded_preview() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-large-inspection-{}.stl",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create large STL fixture");
        writeln!(file, "solid large").expect("write header");
        for triangle in 0..8_001 {
            let x = triangle as f32 * 0.01;
            writeln!(
                file,
                "facet normal 0 0 1\nouter loop\nvertex {x} 0 0\nvertex {x} 1 0\nvertex {x} 0 1\nendloop\nendfacet"
            )
            .expect("write triangle");
        }
        writeln!(file, "endsolid large").expect("write footer");
        drop(file);

        let inspection = inspect_stl(path.to_str().expect("utf8 path")).expect("inspect STL");
        std::fs::remove_file(path).expect("remove fixture");

        assert_eq!(inspection.triangles, 8_001);
        assert!(!inspection.preview_triangles.is_empty());
        assert!(inspection.preview_triangles.len() <= PREVIEW_TRIANGLE_LIMIT);
        assert_eq!(
            inspection.preview_triangles.len(),
            inspection.preview_triangle_indices.len()
        );
        assert!(inspection.coarse_preview_triangles.len() <= COARSE_PREVIEW_TRIANGLE_LIMIT);
        assert!(
            inspection
                .preview_triangle_indices
                .windows(2)
                .all(|indices| indices[0] < indices[1])
        );
        assert!(inspection.max_mm[0] - inspection.min_mm[0] > 79.0);
    }

    #[test]
    fn dense_stl_preview_keeps_a_connected_surface_instead_of_scattered_facets() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-connected-inspection-{}.stl",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create dense STL fixture");
        writeln!(file, "solid grid").expect("write header");
        for y in 0..80 {
            for x in 0..80 {
                let x0 = x as f32;
                let x1 = x0 + 1.0;
                let y0 = y as f32;
                let y1 = y0 + 1.0;
                writeln!(
                    file,
                    "facet normal 0 0 1\nouter loop\nvertex {x0} {y0} 0\nvertex {x1} {y0} 0\nvertex {x1} {y1} 0\nendloop\nendfacet\nfacet normal 0 0 1\nouter loop\nvertex {x0} {y0} 0\nvertex {x1} {y1} 0\nvertex {x0} {y1} 0\nendloop\nendfacet",
                )
                .expect("write grid triangles");
            }
        }
        for line in 0..512 {
            let z = 20.0 + line as f32 * 0.01;
            writeln!(
                file,
                "facet normal 0 0 0\nouter loop\nvertex -100 -100 {z}\nvertex 0 0 {z}\nvertex 100 100 {z}\nendloop\nendfacet",
            )
            .expect("write degenerate line facet");
        }
        writeln!(file, "endsolid grid").expect("write footer");
        drop(file);

        let inspection = inspect_stl(path.to_str().expect("utf8 path")).expect("inspect STL");
        std::fs::remove_file(path).expect("remove fixture");

        assert_eq!(inspection.triangles, 80 * 80 * 2 + 512);
        assert_eq!(
            [
                inspection.max_mm[0] - inspection.min_mm[0],
                inspection.max_mm[1] - inspection.min_mm[1],
                inspection.max_mm[2] - inspection.min_mm[2],
            ],
            [80.0, 80.0, 0.0],
        );
        assert!(!inspection.preview_triangles.is_empty());
        assert!(inspection.preview_triangles.len() <= PREVIEW_TRIANGLE_LIMIT);
        assert!(!inspection.coarse_preview_triangles.is_empty());
        assert!(inspection.coarse_preview_triangles.len() <= COARSE_PREVIEW_TRIANGLE_LIMIT);
        assert!(inspection.coarse_preview_triangles.len() < inspection.preview_triangles.len());
        assert!(inspection.detail_preview_triangles.len() > inspection.preview_triangles.len());
        assert!(inspection.detail_preview_triangles.len() <= DETAIL_PREVIEW_TRIANGLE_LIMIT);
        assert_eq!(inspection.detail_preview_triangles.len(), 80 * 80 * 2);
        let vertex = |values: &[f32; 9], offset: usize| {
            (
                values[offset].to_bits(),
                values[offset + 1].to_bits(),
                values[offset + 2].to_bits(),
            )
        };
        let mut edges = HashMap::new();
        for triangle in &inspection.preview_triangles {
            let vertices = [
                vertex(triangle, 0),
                vertex(triangle, 3),
                vertex(triangle, 6),
            ];
            for edge in [(0, 1), (1, 2), (2, 0)] {
                let mut endpoints = [vertices[edge.0], vertices[edge.1]];
                endpoints.sort_unstable();
                *edges.entry(endpoints).or_insert(0usize) += 1;
            }
        }
        let shared_edges = edges.values().filter(|count| **count >= 2).count();
        assert!(
            shared_edges > inspection.preview_triangles.len() / 2,
            "clustered preview should retain a visibly connected surface",
        );
        let mut coarse_edges = HashMap::new();
        for triangle in &inspection.coarse_preview_triangles {
            let vertices = [
                vertex(triangle, 0),
                vertex(triangle, 3),
                vertex(triangle, 6),
            ];
            for edge in [(0, 1), (1, 2), (2, 0)] {
                let mut endpoints = [vertices[edge.0], vertices[edge.1]];
                endpoints.sort_unstable();
                *coarse_edges.entry(endpoints).or_insert(0usize) += 1;
            }
        }
        let coarse_shared_edges = coarse_edges.values().filter(|count| **count >= 2).count();
        assert!(
            coarse_shared_edges > inspection.coarse_preview_triangles.len() / 2,
            "coarse preview should retain a visibly connected surface",
        );
        let preview_x = inspection
            .preview_triangles
            .iter()
            .flat_map(|triangle| [triangle[0], triangle[3], triangle[6]]);
        let preview_y = inspection
            .preview_triangles
            .iter()
            .flat_map(|triangle| [triangle[1], triangle[4], triangle[7]]);
        assert!(preview_x.clone().fold(f32::NEG_INFINITY, f32::max) > 78.0);
        assert!(preview_y.clone().fold(f32::NEG_INFINITY, f32::max) > 78.0);
        assert!(preview_x.fold(f32::INFINITY, f32::min) >= 0.0);
        assert!(preview_y.fold(f32::INFINITY, f32::min) >= 0.0);
        assert!(
            inspection
                .preview_triangles
                .iter()
                .flat_map(|triangle| [triangle[2], triangle[5], triangle[8]])
                .all(|z| z == 0.0)
        );
    }

    #[test]
    fn stl_inspection_rejects_non_finite_coordinates() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-invalid-inspection-{}.stl",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create invalid STL fixture");
        writeln!(file, "solid invalid\nfacet normal 0 0 1\nouter loop\nvertex NaN 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid invalid")
            .expect("write fixture");
        drop(file);

        let result = inspect_stl(path.to_str().expect("utf8 path"));
        std::fs::remove_file(path).expect("remove fixture");

        assert!(matches!(result, Err(EngineError::Parse(_))));
    }

    #[test]
    fn stl_inspection_rejects_extreme_finite_coordinates() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-extreme-inspection-{}.stl",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create extreme STL fixture");
        writeln!(file, "solid extreme\nfacet normal 0 0 1\nouter loop\nvertex 3e38 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid extreme")
            .expect("write fixture");
        drop(file);

        let result = inspect_stl(path.to_str().expect("utf8 path"));
        std::fs::remove_file(path).expect("remove fixture");

        assert!(matches!(result, Err(EngineError::Parse(_))));
    }

    #[test]
    fn ascii_stl_rejects_an_oversized_single_line() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-long-line-inspection-{}.stl",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create long-line STL fixture");
        file.write_all(b"solid ").expect("write STL prefix");
        file.write_all(&vec![b'x'; MAX_TEXT_LINE_BYTES + 1])
            .expect("write oversized STL line");
        drop(file);

        let result = inspect_stl(path.to_str().expect("utf8 path"));
        std::fs::remove_file(path).expect("remove fixture");

        assert!(matches!(result, Err(EngineError::Parse(_))));
    }

    #[test]
    fn mutated_stl_corpus_never_panics_or_returns_unbounded_geometry() {
        const CASES_PER_SEED: usize = 192;
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-mutated-stl-{}.stl",
            std::process::id(),
        ));
        let ascii = b"solid seed\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid seed\n".to_vec();
        let seeds = [ascii, binary_triangle_stl()];

        for (seed_index, seed) in seeds.iter().enumerate() {
            for case in 0..CASES_PER_SEED {
                std::fs::write(&path, deterministic_mutation(seed, case))
                    .expect("write mutated STL");
                let outcome = catch_unwind(AssertUnwindSafe(|| {
                    inspect_stl(path.to_str().expect("utf8 mutation path"))
                }));
                let parsed = outcome.unwrap_or_else(|_| {
                    panic!("STL parser panicked for seed {seed_index}, mutation {case}")
                });
                if let Ok(inspection) = parsed {
                    assert!(inspection.preview_triangles.len() <= PREVIEW_TRIANGLE_LIMIT);
                    assert!(
                        inspection.coarse_preview_triangles.len() <= COARSE_PREVIEW_TRIANGLE_LIMIT
                    );
                    assert_eq!(
                        inspection.preview_triangles.len(),
                        inspection.preview_triangle_indices.len(),
                    );
                    assert!(
                        inspection
                            .min_mm
                            .iter()
                            .chain(inspection.max_mm.iter())
                            .all(|value| value.is_finite())
                    );
                    assert!(inspection.preview_triangles.iter().flatten().all(|value| {
                        value.is_finite() && value.abs() <= MAX_STL_COORDINATE_ABS_MM
                    }));
                    assert!(
                        inspection
                            .coarse_preview_triangles
                            .iter()
                            .flatten()
                            .all(|value| value.is_finite()
                                && value.abs() <= MAX_STL_COORDINATE_ABS_MM)
                    );
                }
            }
        }
        std::fs::remove_file(path).expect("remove mutated STL fixture");
    }

    #[test]
    fn toolpath_roles_cover_surface_support_and_adhesion_labels() {
        assert_eq!(
            ToolpathRole::from_label("Outer wall"),
            ToolpathRole::OuterWall
        );
        assert_eq!(
            ToolpathRole::from_label("Bottom surface"),
            ToolpathRole::BottomSurface
        );
        assert_eq!(
            ToolpathRole::from_label("Internal solid infill"),
            ToolpathRole::InternalSolid
        );
        assert_ne!(
            ToolpathRole::from_label("Top surface"),
            ToolpathRole::from_label("Internal solid infill")
        );
        assert_ne!(
            ToolpathRole::from_label("Top surface"),
            ToolpathRole::from_label("Bottom surface")
        );
        assert_eq!(
            ToolpathRole::from_label("Support interface"),
            ToolpathRole::Support
        );
        assert_eq!(
            ToolpathRole::from_label("Overhang wall"),
            ToolpathRole::Bridge
        );
        assert_eq!(ToolpathRole::from_label("Raft"), ToolpathRole::Adhesion);
        assert_ne!(
            ToolpathRole::from_label("Outer wall"),
            ToolpathRole::from_label("Inner wall")
        );
    }

    #[test]
    fn gcode_trace_preserves_source_lines_arcs_and_checkpoint_modes() {
        let path =
            std::env::temp_dir().join(format!("duckyslicer-source-{}.gcode", std::process::id()));
        let data = "G90\r\nM82\r\n;LAYER:0\r\n;Z:0.2\r\nG0 X10 Y10 Z0.2 F1800\r\nG1 X12 E1.5\r\n;LAYER:1\r\n;Z:0.4\r\nG0 Z0.4\r\n;TYPE:Bridge infill\r\nT2\r\nG2X22I5E2\r\nG1 E1.5\r\nG0 Y30\r\n";
        std::fs::write(&path, data).unwrap();
        let path = path.to_str().unwrap();
        let cold = preview_trace::read(path, 1, 0).unwrap();
        let _ = preview_gcode(path, 0, usize::MAX).unwrap();
        let warm = preview_trace::read(path, 1, 0).unwrap();
        assert_eq!(cold, warm);
        assert_eq!(warm[0], 4);
        assert_eq!(warm.len(), 1 + 4 * 16);
        let arc = &warm[17..33];
        assert_eq!(arc[0], 12);
        assert!(data[arc[1] as usize..].starts_with("G2X22I5E2"));
        assert_eq!(arc[3] & 0xff, 0x26);
        assert_eq!(f32::from_bits(arc[10] as u32), 0.5);
        assert_eq!(f32::from_bits(arc[11] as u32), 30.0);
        assert_eq!(f32::from_bits(arc[14] as u32), 5.0);
        assert!(f32::from_bits(arc[15] as u32) < 0.0);
        let page = preview_trace::read(path, 1, 2).unwrap();
        assert_eq!(page[1..], warm[33..]);
        assert_eq!(f32::from_bits(page[11] as u32), -0.5);
        let inferred = "G90\nM83\nG0X1Y1Z0.2\nG1X2E1\nG1Z0.4X3E1\nG1X4E1\n";
        std::fs::write(path, inferred).unwrap();
        let page = preview_trace::read(path, 1, 0).unwrap();
        assert_eq!(page[1], 5);
        assert_eq!(page[0], 2);
        assert_eq!(page, preview_trace::read(path, 1, 0).unwrap());
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn gcode_preview_keeps_extrusion_paths_and_z_for_requested_range() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-preview-{}-{}.gcode",
            std::process::id(),
            std::thread::current().name().unwrap_or("test")
        ));
        let mut file = File::create(&path).expect("create fixture");
        writeln!(file, "M83\n;LAYER_CHANGE\n;Z:0.2\n;TYPE:Outer wall\nG1 X10 Y10\nG1 X20 Y10 E1\n;TYPE:Bottom surface\nG1 X20 Y20 E1\n;LAYER_CHANGE\n;Z:0.4\n;TYPE:Internal solid infill\nG1 X10 Y20 E1\n;TYPE:Top surface\nG1 X10 Y10 E1")
            .expect("write fixture");
        drop(file);

        let path = path.to_str().expect("utf8 path");
        let preview = preview_gcode(path, 0, 1).expect("parse gcode");
        let clamped = preview_gcode(path, 99, 120).expect("clamp layer range");
        std::fs::remove_file(path).expect("remove fixture");

        assert_eq!(preview.layer_count, 2);
        assert_eq!(preview.start_layer, 0);
        assert_eq!(preview.end_layer, 1);
        assert_eq!(preview.min_z_mm, 0.2);
        assert_eq!(preview.max_z_mm, 0.4);
        assert_eq!(preview.layer_z_values, vec![0.2, 0.4]);
        assert_eq!(clamped.layer_z_values, vec![0.4]);
        assert_eq!(
            preview.segments,
            vec![
                [10.0, 10.0, 20.0, 10.0, 0.2, 0.0, 0.0],
                [20.0, 10.0, 20.0, 20.0, 0.2, 9.0, 0.0],
                [20.0, 20.0, 10.0, 20.0, 0.4, 4.0, 0.0],
                [10.0, 20.0, 10.0, 10.0, 0.4, 3.0, 0.0],
            ]
        );
        assert_eq!(clamped.start_layer, 1);
        assert_eq!(clamped.end_layer, 1);

        let payload = preview_payload(preview).expect("encode binary preview payload");
        assert_eq!(
            payload.len(),
            PREVIEW_HEADER_FLOATS + 2 + 4 * TOOLPATH_SEGMENT_FLOATS + 4 * PREVIEW_PATH_FLOATS
        );
        assert_eq!(payload[0], PREVIEW_PAYLOAD_MAGIC);
        assert_eq!(payload[1], PREVIEW_PAYLOAD_VERSION);
        assert_eq!(&payload[2..7], &[0.0, 1.0, 2.0, 0.2, 0.4]);
        assert_eq!(&payload[7..10], &[4.0, 4.0, 2.0]);
        assert_eq!(payload[10], 1.0);
        assert_eq!(payload[10 + ToolpathRole::BottomSurface as usize], 1.0);
        assert_eq!(
            &payload[PREVIEW_HEADER_FLOATS..PREVIEW_HEADER_FLOATS + 2],
            &[0.2, 0.4]
        );
        assert_eq!(
            payload[PREVIEW_HEADER_FLOATS + 2 + 5],
            ToolpathRole::OuterWall.code()
        );
        assert_eq!(
            payload[PREVIEW_HEADER_FLOATS + 2 + TOOLPATH_SEGMENT_FLOATS + 5],
            ToolpathRole::BottomSurface.code()
        );
        assert_eq!(&payload[payload.len() - 4..], &[1.0, 2.0, 3.0, 4.0]);
    }

    #[test]
    fn preview_surface_samples_arcs_without_filling_holes_or_single_layers() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-surface-preview-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create preview fixture");
        writeln!(file, "G90\nM83\nT2").unwrap();
        for layer in 1..=4 {
            writeln!(
                file,
                ";LAYER_CHANGE\n;Z:{}\n;TYPE:Outer wall\nG1 X10 Y0\n\
                 G3 X10 Y0 I-10 J0 E1\n;TYPE:Sparse infill\nG1 X-10 Y0 E1",
                layer as f32 / 2.0
            )
            .unwrap();
        }
        drop(file);
        let path = path.to_str().unwrap();
        let single = preview_gcode(path, 1, 1).unwrap();
        let range = preview_gcode(path, 1, 3).unwrap();
        std::fs::remove_file(path).unwrap();
        assert!(single.surface.is_none());
        let tail = PREVIEW_HEADER_FLOATS
            + range.layer_z_values.len()
            + range.segments.len() * TOOLPATH_SEGMENT_FLOATS
            + range.paths.len() * PREVIEW_PATH_FLOATS;
        let payload = preview_payload(range).unwrap();
        assert_eq!(payload[tail], 0.35);
        let points = payload[tail + 1..].chunks_exact(SURFACE_POINT_FLOATS);
        assert!(points.remainder().is_empty());
        assert!(points.len() > 256);
        let (mut dark, mut bright) = (1.15f32, 0.45f32);
        for point in points {
            assert!((point[0].hypot(point[1]) - 10.0).abs() < 0.02);
            assert!((1.0..=2.0).contains(&point[2]));
            assert_eq!(point[3], ToolpathRole::OuterWall.code());
            assert_eq!(point[4], 2.0);
            assert!((0.45..=1.15).contains(&point[5]));
            dark = dark.min(point[5]);
            bright = bright.max(point[5]);
        }
        assert!(bright - dark > 0.2);
    }

    #[test]
    fn preview_surface_coarsens_dense_grids_and_abandons_excessive_sampling() {
        let mut grid = SurfaceGrid::new();
        for y in -100..100 {
            let y = y as f32 * 0.35;
            assert!(grid.sample([-90., y, 90., y, 0.2, 3., 1.], ToolpathRole::TopSurface, 1));
            assert!(grid.voxels.len() <= MAX_SURFACE_POINTS);
        }
        let surface = grid.finish().unwrap();
        assert!(surface.pitch > 0.35);
        assert!(surface.points.len() <= MAX_SURFACE_POINTS);
        assert!(surface.points.iter().any(|p| p[0] < -89.));
        assert!(surface.points.iter().any(|p| p[0] > 89.));

        let mut paths = PreviewPathAccumulator {
            surface: Some(SurfaceGrid::new()),
            ..Default::default()
        };
        paths.push(
            0,
            ToolpathRole::OuterWall,
            0,
            [0., 0., 1_000_000., 0., 0.25, 0., 0.],
        );
        assert!(paths.surface.is_none());
        assert_eq!(paths.finish().segments.len(), 1);
        let mut grid = SurfaceGrid::new();
        grid.samples_left = 10;
        assert!(!grid.sample([0., 0., 10., 0., 0.25, 0., 0.], ToolpathRole::OuterWall, 0));
    }

    #[test]
    fn gcode_preview_uses_stroke_midpoints_only_inside_nonplanar_markers() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-nonplanar-preview-{}.gcode",
            std::process::id(),
        ));
        std::fs::write(
            &path,
            "G90\nM83\n;LAYER_CHANGE\n;Z:0.25\n;TYPE:Top surface\n\
             G1 X1 Y1 Z0.2 E1\n\
             ;DUCKY_NONPLANAR_BEGIN\n\
             G1 X2 Y1 Z0.1875 E1\nG1 X3 Y1 Z0.1875 E1\nG1 X4 Y1 Z0.25 E1\n\
             ;DUCKY_NONPLANAR_END\nG1 X5 Y1 Z0.3 E1\n\
             ;DUCKY_NONPLANAR_BEGIN\nG1 X6 Y1 ZNaN E1\nG1 X7 Y1 Z9999999 E1\n\
             ;LAYER_CHANGE\n;Z:0.5\nG1 X8 Y1 Z0.4 E1\n",
        )
        .expect("write nonplanar G-code fixture");
        let path = path.to_str().expect("utf8 path");
        let first = preview_gcode(path, 0, 0).expect("parse nonplanar stroke");
        let second = preview_gcode(path, 1, 1).expect("parse following layer");
        std::fs::remove_file(path).expect("remove fixture");

        assert_eq!(first.layer_count, 2);
        assert_eq!(first.layer_z_values, vec![0.25]);
        assert_eq!((first.min_z_mm, first.max_z_mm), (0.1875, 0.25));
        assert_eq!(first.paths.len(), 1);
        assert_eq!(
            first.segments.iter().map(|s| s[4]).collect::<Vec<_>>(),
            vec![0.25, 0.21875, 0.1875, 0.21875, 0.25, 0.25, 0.25],
        );
        let payload = preview_payload(first).expect("encode variable heights");
        assert_eq!(
            payload[PREVIEW_HEADER_FLOATS + 1 + TOOLPATH_SEGMENT_FLOATS + 4],
            0.21875
        );
        assert_eq!(second.layer_z_values, vec![0.5]);
        assert_eq!((second.min_z_mm, second.max_z_mm), (0.5, 0.5));
        assert_eq!(second.segments[0][4], 0.5);
    }

    #[test]
    fn gcode_preview_accepts_orca_bambu_layer_markers() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-bambu-preview-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create Bambu G-code fixture");
        writeln!(
            file,
            "M83\n; CHANGE_LAYER\n; Z_HEIGHT: 0.2\n; LAYER_HEIGHT: 0.2\nG1 X10 E1\n; CHANGE_LAYER\n; Z_HEIGHT: 0.48\n; LAYER_HEIGHT: 0.28\nG1 X20 E1"
        )
        .expect("write Bambu G-code fixture");
        drop(file);

        let preview = preview_gcode(path.to_str().expect("utf8 path"), 0, usize::MAX)
            .expect("parse Orca Bambu layer markers");
        std::fs::remove_file(path).expect("remove Bambu G-code fixture");

        assert_eq!(preview.layer_count, 2);
        assert_eq!(preview.layer_z_values, vec![0.2, 0.48]);
        assert_eq!(preview.min_z_mm, 0.2);
        assert_eq!(preview.max_z_mm, 0.48);
        assert_eq!(preview.segments.len(), 2);
    }

    #[test]
    fn gcode_preview_preserves_tool_changes_as_distinct_paths() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-multitool-preview-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create multi-tool fixture");
        writeln!(
            file,
            "M83\n;LAYER_CHANGE\n;Z:0.2\n;TYPE:Outer wall\nT0\nG1 X10 Y10\nG1 X20 Y10 E1\nT1\nG1 X30 Y10 E1\nT255\nG1 X40 Y10 E1",
        )
        .expect("write multi-tool fixture");
        drop(file);

        let preview =
            preview_gcode(path.to_str().expect("utf8 path"), 0, 0).expect("parse multi-tool gcode");
        std::fs::remove_file(path).expect("remove fixture");

        assert_eq!(preview.segments.len(), 3);
        assert_eq!(preview.segments[0][6], 0.0);
        assert_eq!(preview.segments[1][6], 1.0);
        assert_eq!(preview.segments[2][6], 1.0);
        assert_eq!(preview.paths.len(), 2);
        assert_eq!(preview.paths[0].end_exclusive, 1);
        assert_eq!(preview.paths[1].end_exclusive, 3);
    }

    #[test]
    fn gcode_preview_payload_rejects_inconsistent_path_metadata() {
        let preview = GcodeLayerPreview {
            start_layer: 0,
            end_layer: 0,
            layer_count: 1,
            min_z_mm: 0.2,
            max_z_mm: 0.2,
            layer_z_values: vec![0.2],
            segments: vec![[0.0, 0.0, 1.0, 0.0, 0.2, ToolpathRole::OuterWall.code(), 0.0]],
            paths: vec![PreviewPathRange {
                start: 0,
                end_exclusive: 2,
                role: ToolpathRole::OuterWall,
            }],
            surface: None,
        };

        assert!(preview_payload(preview).is_err());
    }

    #[test]
    fn gcode_preview_follows_standard_xyz_modes_and_g92_origins() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-positioning-preview-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create positioning fixture");
        writeln!(
            file,
            "G90\nM83\n;LAYER_CHANGE\n;Z:0.2\n;TYPE:Outer wall\nG1 X100 Y100\nG91\nG1 X10 Y0 E1\nG90\nG92 X0 Y0\nG1 X20 Y10 E1",
        )
        .expect("write positioning fixture");
        drop(file);

        let preview = preview_gcode(path.to_str().expect("utf8 path"), 0, 0)
            .expect("parse positioning modes");
        std::fs::remove_file(path).expect("remove fixture");

        assert_eq!(
            preview.segments,
            vec![
                [100.0, 100.0, 110.0, 100.0, 0.2, 0.0, 0.0],
                [110.0, 100.0, 130.0, 110.0, 0.2, 0.0, 0.0],
            ],
        );
    }

    #[test]
    fn gcode_preview_tessellates_arcs_and_keeps_the_following_path_connected() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-arc-preview-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create arc fixture");
        writeln!(
            file,
            "G90\nM83\n;LAYER_CHANGE\n;Z:0.2\n;TYPE:Outer wall\nG1 X0 Y0\nG3 X10 Y0 I5 E1\nG1 X20 Y0 E1",
        )
        .expect("write arc fixture");
        drop(file);

        let preview =
            preview_gcode(path.to_str().expect("utf8 path"), 0, 0).expect("parse arc fixture");
        std::fs::remove_file(path).expect("remove fixture");

        assert!(
            preview.segments.len() > 2,
            "the arc must not collapse to one chord"
        );
        assert_eq!(preview.segments.first().expect("first arc")[0], 0.0);
        assert_eq!(preview.segments.last().expect("following line")[0], 10.0);
        assert_eq!(preview.segments.last().expect("following line")[2], 20.0);
        assert!(preview.segments.windows(2).all(|pair| {
            (pair[0][2] - pair[1][0]).abs() < 0.000_1 && (pair[0][3] - pair[1][1]).abs() < 0.000_1
        }));
    }

    #[test]
    fn oversized_gcode_preview_simplifies_a_path_without_turning_it_into_particles() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-continuous-preview-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create continuous G-code fixture");
        writeln!(
            file,
            "M83\n;LAYER_CHANGE\n;Z:0.2\n;TYPE:Outer wall\nG1 X0 Y0"
        )
        .expect("write preview header");
        for x in 1..=(MAX_PREVIEW_SEGMENTS + 1) {
            writeln!(file, "G1 X{x} Y0 E1").expect("write continuous extrusion");
        }
        drop(file);

        let preview = preview_gcode(path.to_str().expect("utf8 path"), 0, 0)
            .expect("parse oversized preview");
        std::fs::remove_file(path).expect("remove fixture");

        assert_eq!(preview.segments.len(), MAX_PREVIEW_SEGMENTS);
        assert_eq!(preview.segments.first().expect("first segment")[0], 0.0);
        assert_eq!(
            preview.segments.last().expect("last segment")[2],
            (MAX_PREVIEW_SEGMENTS + 1) as f32,
        );
        assert!(
            preview
                .segments
                .windows(2)
                .all(|pair| pair[0][2] == pair[1][0] && pair[0][3] == pair[1][1])
        );
    }

    #[test]
    fn path_simplification_preserves_high_information_vertices() {
        let source = vec![
            [0.0, 0.0, 1.0, 0.0, 0.2, 0.0, 0.0],
            [1.0, 0.0, 2.0, 0.0, 0.2, 0.0, 0.0],
            [2.0, 0.0, 3.0, 10.0, 0.2, 0.0, 0.0],
            [3.0, 10.0, 4.0, 0.0, 0.2, 0.0, 0.0],
            [4.0, 0.0, 5.0, 0.0, 0.2, 0.0, 0.0],
        ];

        let simplified = simplify_continuous_path(source, 2);

        assert_eq!(simplified.len(), 2);
        assert_eq!(simplified.first().expect("first segment")[..2], [0.0, 0.0]);
        assert_eq!(simplified.last().expect("last segment")[2..4], [5.0, 0.0]);
        assert!(simplified.iter().any(|segment| {
            [segment[0], segment[1]] == [3.0, 10.0] || [segment[2], segment[3]] == [3.0, 10.0]
        }));
        assert!(
            simplified
                .windows(2)
                .all(|pair| { pair[0][2] == pair[1][0] && pair[0][3] == pair[1][1] })
        );
    }

    #[test]
    fn path_simplification_keeps_closed_contours_closed_and_deterministic() {
        let source = vec![
            [0.0, 0.0, 10.0, 0.0, 0.2, 0.0, 0.0],
            [10.0, 0.0, 10.0, 10.0, 0.2, 0.0, 0.0],
            [10.0, 10.0, 0.0, 10.0, 0.2, 0.0, 0.0],
            [0.0, 10.0, 0.0, 0.0, 0.2, 0.0, 0.0],
        ];

        let first = simplify_continuous_path(source.clone(), 3);
        let second = simplify_continuous_path(source, 3);

        assert_eq!(first, second);
        assert_eq!(first.len(), 3);
        assert_eq!(first.first().expect("first segment")[..2], [0.0, 0.0]);
        assert_eq!(first.last().expect("last segment")[2..4], [0.0, 0.0]);
        assert!(
            first
                .windows(2)
                .all(|pair| { pair[0][2] == pair[1][0] && pair[0][3] == pair[1][1] })
        );
    }

    #[test]
    fn path_compaction_prioritizes_connected_outer_contours_over_sparse_infill() {
        let paths = (0..8)
            .map(|path_index| PreviewPath {
                order: path_index,
                layer: path_index,
                role: if path_index % 2 == 0 {
                    ToolpathRole::OuterWall
                } else {
                    ToolpathRole::Infill
                },
                tool: 0,
                segments: (0..4)
                    .map(|segment_index| {
                        let x = (path_index * 10 + segment_index) as f32;
                        [
                            x,
                            path_index as f32,
                            x + 1.0,
                            path_index as f32,
                            path_index as f32,
                            (path_index % 2 * 2) as f32,
                            0.0,
                        ]
                    })
                    .collect(),
            })
            .collect();

        let compacted = compact_preview_paths(paths, 12);

        assert!(
            compacted
                .iter()
                .map(|path| path.segments.len())
                .sum::<usize>()
                <= 12
        );
        assert!(
            compacted
                .iter()
                .all(|path| path.role == ToolpathRole::OuterWall)
        );
        assert!(compacted.iter().all(|path| path.segments.len() == 3));
        assert!(compacted.iter().all(|path| {
            path.segments
                .windows(2)
                .all(|pair| pair[0][2] == pair[1][0] && pair[0][3] == pair[1][1])
        }));
        assert!(compacted.iter().any(|path| path.layer == 0));
        assert!(compacted.iter().any(|path| path.layer == 6));
    }

    #[test]
    fn dense_outer_wall_compaction_keeps_every_layer_visible() {
        let paths = (0..30)
            .flat_map(|layer| {
                [ToolpathRole::OuterWall, ToolpathRole::Infill].map(|role| PreviewPath {
                    order: layer * 2 + role as usize,
                    layer,
                    role,
                    tool: 0,
                    segments: (0..20)
                        .map(|segment| {
                            let x = segment as f32;
                            [
                                x,
                                layer as f32,
                                x + 1.0,
                                layer as f32,
                                layer as f32,
                                role.code(),
                                0.0,
                            ]
                        })
                        .collect(),
                })
            })
            .collect();

        let compacted = compact_preview_paths(paths, 120);
        let outer_layers: HashSet<_> = compacted
            .iter()
            .filter(|path| path.role == ToolpathRole::OuterWall)
            .map(|path| path.layer)
            .collect();

        assert_eq!(outer_layers, (0..30).collect());
        assert!(
            compacted
                .iter()
                .map(|path| path.segments.len())
                .sum::<usize>()
                <= 120
        );
        assert!(compacted.iter().all(|path| {
            path.segments
                .windows(2)
                .all(|pair| pair[0][2] == pair[1][0] && pair[0][3] == pair[1][1])
        }));
    }

    #[test]
    fn gcode_preview_rejects_an_oversized_single_line() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-long-line-preview-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create long-line G-code fixture");
        file.write_all(&vec![b';'; MAX_TEXT_LINE_BYTES + 1])
            .expect("write oversized G-code line");
        drop(file);

        let result = preview_gcode(path.to_str().expect("utf8 path"), 0, 1);
        std::fs::remove_file(path).expect("remove fixture");

        assert!(
            matches!(result, Err(EngineError::Parse(message)) if message.contains("line exceeds"))
        );
    }

    #[test]
    fn gcode_preview_ignores_non_finite_motion_coordinates() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-non-finite-preview-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create non-finite G-code fixture");
        writeln!(
            file,
            "M83\n;LAYER_CHANGE\n;Z:0.2\nG1 XNaN Yinf E1\nG1 X10 Y10 E1"
        )
        .expect("write fixture");
        drop(file);

        let preview = preview_gcode(path.to_str().expect("utf8 path"), 0, 0)
            .expect("parse bounded coordinates");
        std::fs::remove_file(path).expect("remove fixture");

        assert_eq!(preview.min_z_mm, 0.2);
        assert_eq!(preview.max_z_mm, 0.2);
        assert_eq!(preview.layer_z_values, vec![0.2]);
        assert_eq!(
            preview.segments,
            vec![[0.0, 0.0, 10.0, 10.0, 0.2, 8.0, 0.0]],
        );
    }

    #[test]
    fn gcode_preview_rejects_relative_extrusion_overflow() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-extrusion-overflow-{}.gcode",
            std::process::id(),
        ));
        let mut file = File::create(&path).expect("create overflow G-code fixture");
        writeln!(file, "M83\n;LAYER_CHANGE\nG1 X1 E3e38\nG1 X2 E3e38").expect("write fixture");
        drop(file);

        let result = preview_gcode(path.to_str().expect("utf8 path"), 0, 0);
        std::fs::remove_file(path).expect("remove fixture");

        assert!(
            matches!(result, Err(EngineError::Parse(message)) if message.contains("out of range"))
        );
    }

    #[test]
    fn mutated_gcode_corpus_never_panics_or_exceeds_preview_limits() {
        const CASES: usize = 384;
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-mutated-preview-{}.gcode",
            std::process::id(),
        ));
        let seed = b"G90\nM83\n;LAYER_CHANGE\n;Z:0.2\n;TYPE:Outer wall\nG1 X0 Y0\nG1 X20 Y0 E1\nG2 X20 Y20 I0 J10 E1\nG1 X0 Y20 E1\n";

        for case in 0..CASES {
            std::fs::write(&path, deterministic_mutation(seed, case))
                .expect("write mutated G-code");
            let outcome = catch_unwind(AssertUnwindSafe(|| {
                preview_gcode(path.to_str().expect("utf8 mutation path"), 0, usize::MAX)
            }));
            let parsed =
                outcome.unwrap_or_else(|_| panic!("G-code parser panicked for mutation {case}"));
            if let Ok(preview) = parsed {
                assert!(preview.layer_count <= MAX_PREVIEW_LAYERS);
                assert!(preview.segments.len() <= MAX_PREVIEW_SEGMENTS);
                assert!(preview.min_z_mm.is_finite() && preview.max_z_mm.is_finite());
                assert!(preview.min_z_mm <= preview.max_z_mm);
                assert!(
                    preview
                        .segments
                        .iter()
                        .flatten()
                        .all(|value| value.is_finite())
                );
            }
        }
        std::fs::remove_file(path).expect("remove mutated G-code fixture");
    }

    #[test]
    fn stl_transform_centers_rotates_scales_and_places_on_bed() {
        let input_path = std::env::temp_dir().join(format!(
            "duckyslicer-transform-input-{}.stl",
            std::process::id(),
        ));
        let output_path = std::env::temp_dir().join(format!(
            "duckyslicer-transform-output-{}.stl",
            std::process::id(),
        ));
        let mut file = File::create(&input_path).expect("create fixture");
        writeln!(
            file,
            "solid model\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 2 0 0\nvertex 2 4 0\nendloop\nendfacet\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 2 4 0\nvertex 0 4 0\nendloop\nendfacet\nendsolid model",
        )
        .expect("write fixture");
        drop(file);

        let transform = StlTransform {
            bed_center_mm: [100.0, 100.0],
            offset_mm: [5.0, -3.0],
            offset_z_mm: 7.0,
            rotation_deg: [0.0, 0.0, 90.0],
            scale: 2.0,
            scale_axes: None,
            mirror: [false; 3],
        };
        transform_stl(
            input_path.to_str().expect("utf8 path"),
            output_path.to_str().expect("utf8 path"),
            &transform,
        )
        .expect("transform stl");
        let inspection = inspect_stl(output_path.to_str().expect("utf8 path")).expect("inspect");

        std::fs::remove_file(input_path).expect("remove fixture");
        std::fs::remove_file(output_path).expect("remove output");
        assert!((inspection.max_mm[0] - inspection.min_mm[0] - 8.0).abs() < 0.001);
        assert!((inspection.max_mm[1] - inspection.min_mm[1] - 4.0).abs() < 0.001);
        assert!((inspection.min_mm[0] - 101.0).abs() < 0.001);
        assert!((inspection.max_mm[1] - 99.0).abs() < 0.001);
        assert_eq!(inspection.min_mm[2], 7.0);
    }

    #[test]
    fn stl_group_transform_preserves_volume_separation_under_one_object_center() {
        let root = std::env::temp_dir();
        let process = std::process::id();
        let left_input = root.join(format!("duckyslicer-group-left-input-{process}.stl"));
        let right_input = root.join(format!("duckyslicer-group-right-input-{process}.stl"));
        let left_output = root.join(format!("duckyslicer-group-left-output-{process}.stl"));
        let right_output = root.join(format!("duckyslicer-group-right-output-{process}.stl"));
        let write_triangle = |path: &Path, offset_x: f32| {
            let mut file = File::create(path).expect("create group fixture");
            writeln!(
                file,
                "solid model\nfacet normal 0 0 1\nouter loop\nvertex {offset_x} 0 0\nvertex {} 0 0\nvertex {offset_x} 1 0\nendloop\nendfacet\nendsolid model",
                offset_x + 1.0,
            )
            .expect("write group fixture");
        };
        write_triangle(&left_input, 0.0);
        write_triangle(&right_input, 10.0);
        let inputs = vec![
            left_input.to_string_lossy().into_owned(),
            right_input.to_string_lossy().into_owned(),
        ];
        let outputs = vec![
            left_output.to_string_lossy().into_owned(),
            right_output.to_string_lossy().into_owned(),
        ];

        transform_stl_group(
            &inputs,
            &outputs,
            None,
            &StlTransform {
                bed_center_mm: [50.0, 50.0],
                offset_mm: [0.0, 0.0],
                offset_z_mm: 0.0,
                rotation_deg: [0.0; 3],
                scale: 1.0,
                scale_axes: None,
                mirror: [false; 3],
            },
        )
        .expect("transform volume group");
        let left = inspect_stl(&outputs[0]).expect("inspect left volume");
        let right = inspect_stl(&outputs[1]).expect("inspect right volume");

        for path in [&left_input, &right_input, &left_output, &right_output] {
            std::fs::remove_file(path).expect("remove group fixture");
        }
        assert!((left.min_mm[0] - 44.5).abs() < 0.001);
        assert!((right.min_mm[0] - 54.5).abs() < 0.001);
        assert!((right.min_mm[0] - left.min_mm[0] - 10.0).abs() < 0.001);
        assert_eq!(left.min_mm[2], 0.0);
        assert_eq!(right.min_mm[2], 0.0);
    }

    #[test]
    fn stl_group_bounds_mask_keeps_auxiliary_volume_out_of_object_frame() {
        let root = std::env::temp_dir();
        let process = std::process::id();
        let model_input = root.join(format!("duckyslicer-mask-model-input-{process}.stl"));
        let auxiliary_input = root.join(format!("duckyslicer-mask-aux-input-{process}.stl"));
        let model_output = root.join(format!("duckyslicer-mask-model-output-{process}.stl"));
        let auxiliary_output = root.join(format!("duckyslicer-mask-aux-output-{process}.stl"));
        let write_triangle = |path: &Path, offset_x: f32| {
            let mut file = File::create(path).expect("create mask fixture");
            writeln!(
                file,
                "solid model\nfacet normal 0 0 1\nouter loop\nvertex {offset_x} 0 0\nvertex {} 0 0\nvertex {offset_x} 1 0\nendloop\nendfacet\nendsolid model",
                offset_x + 1.0,
            )
            .expect("write mask fixture");
        };
        write_triangle(&model_input, 0.0);
        write_triangle(&auxiliary_input, 100.0);
        let inputs = vec![
            model_input.to_string_lossy().into_owned(),
            auxiliary_input.to_string_lossy().into_owned(),
        ];
        let outputs = vec![
            model_output.to_string_lossy().into_owned(),
            auxiliary_output.to_string_lossy().into_owned(),
        ];

        transform_stl_group(
            &inputs,
            &outputs,
            Some(&[true, false]),
            &StlTransform {
                bed_center_mm: [50.0, 50.0],
                offset_mm: [0.0, 0.0],
                offset_z_mm: 0.0,
                rotation_deg: [0.0; 3],
                scale: 1.0,
                scale_axes: None,
                mirror: [false; 3],
            },
        )
        .expect("transform masked volume group");
        let model = inspect_stl(&outputs[0]).expect("inspect masked model");
        let auxiliary = inspect_stl(&outputs[1]).expect("inspect masked auxiliary");

        for path in [
            &model_input,
            &auxiliary_input,
            &model_output,
            &auxiliary_output,
        ] {
            std::fs::remove_file(path).expect("remove mask fixture");
        }
        assert!((model.min_mm[0] - 49.5).abs() < 0.001);
        assert!((auxiliary.min_mm[0] - 149.5).abs() < 0.001);
    }

    #[test]
    fn stl_transform_mirrors_axes_before_rotation() {
        let transform = StlTransform {
            bed_center_mm: [0.0, 0.0],
            offset_mm: [0.0, 0.0],
            offset_z_mm: 0.0,
            rotation_deg: [0.0; 3],
            scale: 2.0,
            scale_axes: None,
            mirror: [true, false, true],
        };

        assert_eq!(
            transformed_vertex([2.0, 4.0, 6.0], [1.0, 2.0, 3.0], -6.0, &transform),
            [-2.0, 4.0, 0.0],
        );
    }

    #[test]
    fn stl_transform_applies_independent_axis_scales() {
        let transform = StlTransform {
            bed_center_mm: [0.0, 0.0],
            offset_mm: [0.0, 0.0],
            offset_z_mm: 0.0,
            rotation_deg: [0.0; 3],
            scale: 2.0,
            scale_axes: Some([2.0, 3.0, 4.0]),
            mirror: [false; 3],
        };

        assert_eq!(
            local_vertex([2.0, 4.0, 6.0], [1.0, 2.0, 3.0], &transform),
            [2.0, 6.0, 12.0],
        );
    }

    #[test]
    fn lay_on_face_aligns_the_selected_transformed_normal_with_world_down() {
        let transform = StlTransform {
            bed_center_mm: [0.0, 0.0],
            offset_mm: [0.0, 0.0],
            offset_z_mm: 0.0,
            rotation_deg: [0.0; 3],
            scale: 1.0,
            scale_axes: Some([1.0, 1.5, 2.0]),
            mirror: [false; 3],
        };
        let request = LayOnFaceRequest {
            transform,
            triangle: [1.0, 0.0, 0.0, 1.0, 1.0, 0.0, 1.0, 0.0, 1.0],
        };

        let result = lay_on_face(&request).expect("face should align");
        let normal = triangle_normal(transformed_face_vertices(
            request.triangle,
            &request.transform,
            result.rotation_deg,
        ));

        assert!(result.ok);
        assert!(normal[0].abs() < 0.001, "normal={normal:?}");
        assert!(normal[1].abs() < 0.001, "normal={normal:?}");
        assert!((normal[2] + 1.0).abs() < 0.001, "normal={normal:?}");
    }

    #[test]
    fn lay_on_face_handles_existing_rotation_non_uniform_scale_and_mirroring() {
        let transform = StlTransform {
            bed_center_mm: [0.0, 0.0],
            offset_mm: [0.0, 0.0],
            offset_z_mm: 0.0,
            rotation_deg: [32.0, -21.0, 47.0],
            scale: 1.4,
            scale_axes: Some([1.4, 0.7, 2.2]),
            mirror: [true, false, false],
        };
        let request = LayOnFaceRequest {
            transform,
            triangle: [0.0, 0.0, 1.0, 1.0, 0.0, 1.0, 0.0, 1.0, 1.0],
        };

        let result = lay_on_face(&request).expect("mirrored face should align");
        let normal = triangle_normal(transformed_face_vertices(
            request.triangle,
            &request.transform,
            result.rotation_deg,
        ));

        assert!(normal[0].abs() < 0.002, "normal={normal:?}");
        assert!(normal[1].abs() < 0.002, "normal={normal:?}");
        assert!((normal[2] + 1.0).abs() < 0.002, "normal={normal:?}");
    }

    #[test]
    fn lay_on_face_rejects_a_degenerate_triangle() {
        let request = LayOnFaceRequest {
            transform: StlTransform {
                bed_center_mm: [0.0, 0.0],
                offset_mm: [0.0, 0.0],
                offset_z_mm: 0.0,
                rotation_deg: [0.0; 3],
                scale: 1.0,
                scale_axes: None,
                mirror: [false; 3],
            },
            triangle: [0.0; 9],
        };

        assert!(lay_on_face(&request).is_err());
    }

    #[test]
    fn stl_transform_rejects_non_finite_coordinates() {
        let input_path = std::env::temp_dir().join(format!(
            "duckyslicer-invalid-transform-input-{}.stl",
            std::process::id(),
        ));
        let output_path = std::env::temp_dir().join(format!(
            "duckyslicer-invalid-transform-output-{}.stl",
            std::process::id(),
        ));
        let mut file = File::create(&input_path).expect("create fixture");
        writeln!(file, "solid invalid\nfacet normal 0 0 1\nouter loop\nvertex NaN 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid invalid")
            .expect("write fixture");
        drop(file);

        let result = transform_stl(
            input_path.to_str().expect("utf8 path"),
            output_path.to_str().expect("utf8 path"),
            &StlTransform {
                bed_center_mm: [100.0, 100.0],
                offset_mm: [0.0, 0.0],
                offset_z_mm: 0.0,
                rotation_deg: [0.0, 0.0, 0.0],
                scale: 1.0,
                scale_axes: None,
                mirror: [false; 3],
            },
        );

        std::fs::remove_file(input_path).expect("remove fixture");
        if output_path.exists() {
            std::fs::remove_file(output_path).expect("remove unexpected output");
        }
        assert!(matches!(result, Err(EngineError::Parse(_))));
    }

    #[test]
    fn stl_transform_rejects_same_input_and_output_without_modifying_source() {
        let path = std::env::temp_dir().join(format!(
            "duckyslicer-same-path-transform-{}.stl",
            std::process::id(),
        ));
        let source = b"solid model\nfacet normal 0 0 1\nouter loop\nvertex 0 0 0\nvertex 1 0 0\nvertex 0 1 0\nendloop\nendfacet\nendsolid model\n";
        std::fs::write(&path, source).expect("write same-path fixture");

        let path_text = path.to_str().expect("utf8 path");
        let result = transform_stl(
            path_text,
            path_text,
            &StlTransform {
                bed_center_mm: [100.0, 100.0],
                offset_mm: [0.0, 0.0],
                offset_z_mm: 0.0,
                rotation_deg: [0.0, 0.0, 0.0],
                scale: 1.0,
                scale_axes: None,
                mirror: [false; 3],
            },
        );
        let after = std::fs::read(&path).expect("read preserved source");
        std::fs::remove_file(path).expect("remove fixture");

        assert!(matches!(result, Err(EngineError::Parse(_))));
        assert_eq!(after, source);
    }
}
