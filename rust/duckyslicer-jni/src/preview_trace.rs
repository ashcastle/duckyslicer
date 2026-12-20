//! An optional page of motion commands from a single layer. This is deliberately
//! independent of the simplified preview. Source positions are byte offsets, not
//! indices into the retained mesh. An arc stays one selectable G-code command.
use super::{
    ArcGeometry, EngineError, LayerIndex, MotionState, open_regular_file, preview_seek,
    read_preview_range,
};

const PAGE_MOVES: usize = 16_384;
const WORDS: usize = 16;

pub(super) struct MotionPage {
    start: usize,
    // Header = total commands in the layer. At most 1 MiB + 4 bytes.
    pub data: Vec<i32>,
}

pub(super) struct Movement {
    pub offset: u64,
    pub start_z: Option<f32>,
    pub end: [f32; 2],
    pub end_known: bool,
    pub delta: f32,
    pub depositing: bool,
    pub opcode: i32,
    pub arc: Option<ArcGeometry>,
}

impl MotionPage {
    pub fn append(&mut self, state: &MotionState, movement: Movement) {
        let index = self.data[0] as usize;
        self.data[0] = self.data[0].saturating_add(1);
        if index < self.start || index - self.start >= PAGE_MOVES {
            return;
        }
        let flags = state.role as i32
            | (state.tool as i32) << 4
            | movement.opcode << 8
            | i32::from(state.known_xy == 3) << 10
            | i32::from(movement.end_known) << 11
            | i32::from(movement.depositing) << 12;
        let [cx, cy, radius, sweep] = movement.arc.map_or([f32::NAN; 4], |arc| {
            [arc.center[0], arc.center[1], arc.radius, arc.sweep]
        });
        let values = [
            state.x,
            state.y,
            movement.start_z.unwrap_or(f32::NAN),
            movement.end[0],
            movement.end[1],
            state.z.unwrap_or(f32::NAN),
            movement.delta,
            state.feed.unwrap_or(f32::NAN),
            cx,
            cy,
            radius,
            sweep,
        ];
        self.data.extend([
            state.line_number as i32,
            movement.offset as i32,
            (movement.offset >> 32) as i32,
            flags,
        ]);
        self.data.extend(values.map(|v| v.to_bits() as i32));
    }
}

pub(super) fn read(path: &str, layer: usize, from: usize) -> Result<Vec<i32>, EngineError> {
    let mut file = open_regular_file(path)?;
    let identity = preview_seek::identity(&file.metadata()?);
    let cached = LayerIndex::lookup(identity, layer);
    let mut fresh = LayerIndex::new();
    let mut page = MotionPage {
        start: from,
        data: vec![0],
    };
    let range = read_preview_range(
        &mut file,
        layer,
        layer,
        cached,
        &mut fresh,
        false,
        Some(&mut page),
    )?;
    if range.start_layer != layer
        || range.layer_count <= layer
        || identity != preview_seek::identity(&file.metadata()?)
        || identity != preview_seek::identity(&std::fs::metadata(path)?)
        || page.data.len() > 1 + PAGE_MOVES * WORDS
    {
        return Err(EngineError::Parse(
            "G-code moved or changed during inspection".into(),
        ));
    }
    if cached.is_none() {
        fresh.publish(identity);
    }
    Ok(page.data)
}
