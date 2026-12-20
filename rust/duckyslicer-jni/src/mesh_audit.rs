//! Exact, on-demand checks on the input STL, independent of the display LOD.
//! Weld only identical coordinates (including +/-0). Sorting primitive arrays
//! keeps the memory ceiling predictable even for highly disconnected inputs.
use super::{EngineError, open_stl_input, triangle_normal, validate_triangle, write_f32};
use serde::Serialize;
use std::fs::OpenOptions;
use std::io::{BufWriter, Write};
use std::path::Path;

type Vertex = [f32; 3];
type Face = [Vertex; 3];
const LIMIT: usize = 262_144;
const SAMPLES: usize = 128;
const REVERSE: u32 = 1 << 31;
const NONE: u32 = u32::MAX;

#[derive(Default, Serialize)]
pub(super) struct Audit {
    ok: bool,
    triangles: usize,
    flat: usize,
    repeated: usize,
    opposed: usize,
    open: usize,
    crowded: usize,
    reversed: usize,
    components: usize,
    conflicts: bool,
    flip: usize,
    volume_mm3: Option<f64>,
    area_mm2: f64,
    // Each sample is one original edge [AX, AY, AZ, BX, BY, BZ].
    // Order: boundary, >2 faces, winding, duplicate, zero area.
    marks: [Vec<[f32; 6]>; 5],
    can_fix: bool,
}

impl Audit {
    fn mark(&mut self, kind: usize, [ax, ay, az]: Vertex, [bx, by, bz]: Vertex) {
        if self.marks[kind].len() < SAMPLES {
            self.marks[kind].push([ax, ay, az, bx, by, bz]);
        }
    }
}

fn subtract(a: Vertex, b: Vertex) -> [f64; 3] {
    std::array::from_fn(|i| f64::from(a[i]) - f64::from(b[i]))
}

fn cross(a: [f64; 3], b: [f64; 3]) -> [f64; 3] {
    std::array::from_fn(|i| {
        let j = (i + 1) % 3;
        let k = (i + 2) % 3;
        a[j] * b[k] - a[k] * b[j]
    })
}

fn area(face: Face) -> f64 {
    let [a, b, c] = face;
    let n = cross(subtract(b, a), subtract(c, a));
    n.iter().map(|x| x * x).sum::<f64>().sqrt() * 0.5
}

fn vertex_ids(faces: &[Face]) -> Vec<[u32; 3]> {
    let mut vertices = Vec::with_capacity(faces.len() * 3);
    for (i, face) in faces.iter().enumerate() {
        for (corner, &point) in face.iter().enumerate() {
            let [x, y, z] = point.map(|v| if v == 0.0 { 0 } else { v.to_bits() });
            vertices.push([x, y, z, (3 * i + corner) as u32]);
        }
    }
    vertices.sort_unstable();
    let mut ids = vec![[0; 3]; faces.len()];
    let mut key = None;
    let mut id = 0;
    for [x, y, z, corner] in vertices {
        if key != Some([x, y, z]) {
            id = corner;
            key = Some([x, y, z]);
        }
        ids[corner as usize / 3][corner as usize % 3] = id;
    }
    ids
}

fn unique_faces(faces: &[Face], ids: &[[u32; 3]], audit: &mut Audit) -> Vec<bool> {
    let mut order = Vec::with_capacity(faces.len());
    for (i, &vertices) in ids.iter().enumerate() {
        let mut key = vertices;
        key.sort_unstable();
        order.push([key[0], key[1], key[2], i as u32]);
    }
    order.sort_unstable();
    let mut kept = vec![true; faces.len()];
    for group in order.chunk_by(|a, b| a[..3] == b[..3]) {
        let base = group[0][3] as usize;
        audit.area_mm2 += area(faces[base]);
        let same_winding =
            |v: [u32; 3]| (0..3).any(|k| v[k] == ids[base][0] && v[(k + 1) % 3] == ids[base][1]);
        for entry in &group[1..] {
            let i = entry[3] as usize;
            kept[i] = false;
            audit.repeated += 1;
            if !same_winding(ids[i]) {
                audit.opposed += 1;
            }
            audit.mark(3, faces[i][0], faces[i][1]);
        }
    }
    kept
}

fn adjacency(faces: &[Face], ids: &[[u32; 3]], kept: &[bool], audit: &mut Audit) -> Vec<[u32; 3]> {
    let mut edges = Vec::with_capacity(faces.len() * 3);
    for (i, v) in ids.iter().enumerate().filter(|(i, _)| kept[*i]) {
        for k in 0..3 {
            let a = v[k];
            let b = v[(k + 1) % 3];
            let direction = if a < b { 0 } else { REVERSE };
            edges.push([a.min(b), a.max(b), (i * 3 + k) as u32 | direction]);
        }
    }
    edges.sort_unstable();
    let mut neighbors = vec![[NONE; 3]; faces.len()];
    let vertex = |corner: u32| faces[corner as usize / 3][corner as usize % 3];
    for group in edges.chunk_by(|a, b| a[..2] == b[..2]) {
        let [a, b, u] = group[0];
        if group.len() != 2 {
            if group.len() == 1 {
                audit.open += 1;
                audit.mark(0, vertex(a), vertex(b));
            } else {
                audit.crowded += 1;
                audit.mark(1, vertex(a), vertex(b));
            }
            continue;
        }
        let v = group[1][2];
        let invert = if (u ^ v) & REVERSE == 0 {
            audit.reversed += 1;
            audit.mark(2, vertex(a), vertex(b));
            REVERSE
        } else {
            0
        };
        let (u, v) = ((u & !REVERSE) as usize, (v & !REVERSE) as usize);
        neighbors[u / 3][u % 3] = (v / 3) as u32 | invert;
        neighbors[v / 3][v % 3] = (u / 3) as u32 | invert;
    }
    neighbors
}

fn orient(faces: &[Face], kept: &[bool], neighbors: &[[u32; 3]], report: &mut Audit) -> Vec<bool> {
    let mut seen = vec![false; faces.len()];
    let mut reverse = vec![false; faces.len()];
    let mut stack = Vec::new();
    for root in 0..faces.len() {
        if !kept[root] || seen[root] {
            continue;
        }
        report.components += 1;
        stack.push(root);
        seen[root] = true;
        while let Some(i) = stack.pop() {
            for &edge in &neighbors[i] {
                if edge == NONE {
                    continue;
                }
                let j = (edge & !REVERSE) as usize;
                let dir = reverse[i] ^ (edge & REVERSE != 0);
                if seen[j] {
                    report.conflicts |= dir != reverse[j];
                } else {
                    seen[j] = true;
                    reverse[j] = dir;
                    stack.push(j);
                }
            }
        }
    }
    // Never guess interior vs exterior for nested or intersecting shells.
    if report.components != 1
        || report.conflicts
        || report.open + report.crowded + report.opposed > 0
    {
        return reverse;
    }
    let origin = faces[0][0];
    let mut volume = 0.;
    for (i, &[a, b, c]) in faces.iter().enumerate().filter(|(i, _)| kept[*i]) {
        let n = cross(subtract(b, origin), subtract(c, origin));
        let v = subtract(a, origin);
        let det = v[0] * n[0] + v[1] * n[1] + v[2] * n[2];
        volume += if reverse[i] { -det } else { det };
    }
    if volume.abs() <= 1e-9 || !volume.is_finite() {
        return reverse;
    }
    report.volume_mm3 = Some(volume.abs() / 6.);
    for i in 0..faces.len() {
        if !kept[i] {
            continue;
        }
        reverse[i] ^= volume < 0.;
        report.flip += usize::from(reverse[i]);
    }
    report.can_fix = report.flip + report.flat + report.repeated > 0;
    reverse
}

fn write_clean(
    output: &Path,
    faces: &[Face],
    kept: &[bool],
    reverse: &[bool],
) -> Result<(), EngineError> {
    // The caller supplies a unique path inside private import staging. Never
    // overwrite or truncate an existing file, even if passed the original path.
    let file = OpenOptions::new()
        .write(true)
        .create_new(true)
        .open(output)?;
    let mut writer = BufWriter::new(file);
    writer.write_all(&[0; 80])?;
    let count = kept.iter().filter(|v| **v).count() as u32;
    writer.write_all(&count.to_le_bytes())?;
    for (i, &source) in faces.iter().enumerate() {
        if !kept[i] {
            continue;
        }
        let mut vertices = source;
        if reverse[i] {
            vertices.swap(1, 2);
        }
        for v in triangle_normal(vertices)
            .into_iter()
            .chain(vertices.into_iter().flatten())
        {
            write_f32(&mut writer, v)?;
        }
        writer.write_all(&0u16.to_le_bytes())?;
    }
    writer.flush()?;
    writer.get_ref().sync_all()?;
    Ok(())
}

pub(super) fn run(path: &str, destination: &str, expected: usize) -> Result<Audit, EngineError> {
    if !(1..=LIMIT).contains(&expected) {
        return Err(EngineError::Parse("Mesh audit limit exceeded".into()));
    }
    let mut file = open_stl_input(path)?;
    let triangles =
        stl_io::create_stl_reader(&mut file).map_err(|e| EngineError::Parse(e.to_string()))?;
    let mut faces = Vec::with_capacity(expected);
    let mut audit = Audit::default();
    for triangle in triangles {
        if audit.triangles >= expected {
            return Err(EngineError::Parse("Mesh triangle count changed".into()));
        }
        let triangle = triangle.map_err(|e| EngineError::Parse(e.to_string()))?;
        validate_triangle(&triangle)?;
        let face = triangle.vertices.map(|v| v.0);
        audit.triangles += 1;
        if area(face) == 0. {
            audit.mark(4, face[0], face[1]);
            audit.flat += 1;
        } else {
            faces.push(face);
        }
    }
    if audit.triangles != expected || faces.is_empty() {
        return Err(EngineError::Empty);
    }
    let ids = vertex_ids(&faces);
    let kept = unique_faces(&faces, &ids, &mut audit);
    let neighbors = adjacency(&faces, &ids, &kept, &mut audit);
    drop(ids);
    let reverse = orient(&faces, &kept, &neighbors, &mut audit);
    if !destination.is_empty() {
        if !audit.can_fix {
            return Err(EngineError::Parse("No unambiguous mesh cleanup".into()));
        }
        write_clean(Path::new(destination), &faces, &kept, &reverse)?;
    }
    audit.ok = true;
    Ok(audit)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cleanup_only_writes_unambiguous_closed_shells() {
        let root = std::env::temp_dir().join(format!("ducky-audit-{}", std::process::id()));
        std::fs::create_dir(&root).unwrap();
        let input = root.join("source.stl");
        let output = root.join("clean.stl");
        let a = [0., 0., -0.];
        let b = [10., 0., 0.];
        let c = [0., 10., 0.];
        let d = [0., 0., 10.];
        let faces = [
            [a, c, b],
            [a, b, d],
            [a, d, c],
            [b, c, d],
            [c, b, a],
            [b, b, b],
        ];
        let save = |data: &[Face], flips: &[bool]| {
            write_clean(&input, data, &vec![true; data.len()], flips).unwrap();
        };
        let inspect = |n: usize, repair: bool| {
            run(
                input.to_str().unwrap(),
                if repair { output.to_str().unwrap() } else { "" },
                n,
            )
        };
        save(&faces, &[false, true, false, false, false, false]);
        let before = std::fs::read(&input).unwrap();
        let report = inspect(6, true).unwrap();
        assert_eq!(
            (report.repeated, report.flat, report.flip, report.reversed),
            (1, 1, 1, 3)
        );
        assert_eq!(report.volume_mm3, Some(1000. / 6.));
        assert_eq!(std::fs::read(&input).unwrap(), before);
        assert!(inspect(6, true).is_err());
        let after = run(output.to_str().unwrap(), "", 4).unwrap();
        assert!(!after.can_fix && after.reversed == 0 && after.flip == 0);
        std::fs::remove_file(&output).unwrap();
        std::fs::remove_file(&input).unwrap();
        save(&faces[..3], &[false; 3]);
        assert_eq!(inspect(3, false).unwrap().open, 3);
        assert!(inspect(3, true).is_err() && !output.exists());
        std::fs::remove_file(&input).unwrap();
        save(&faces[..5], &[false, false, false, false, true]);
        assert_eq!(inspect(5, false).unwrap().opposed, 1);
        assert!(inspect(5, true).is_err() && !output.exists());
        std::fs::remove_file(&input).unwrap();
        save(&faces[..4], &[true; 4]);
        assert_eq!(inspect(4, false).unwrap().flip, 4);
        std::fs::remove_file(&input).unwrap();
        std::fs::remove_dir(root).unwrap();
    }
}
