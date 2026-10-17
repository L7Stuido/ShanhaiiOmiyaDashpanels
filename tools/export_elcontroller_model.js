#!/usr/bin/env node

const fs = require('fs');
const path = require('path');

const [input, outputDirectory] = process.argv.slice(2);
if (!input || !outputDirectory) {
    throw new Error('Usage: node tools/export_elcontroller_model.js <input.bbmodel> <output-directory>');
}

const model = JSON.parse(fs.readFileSync(input, 'utf8'));
// The Blockbench cockpit source is deliberately lowered by two pixels in its
// block after its bounds have been normalized for the OBJ loader.
const MODEL_OFFSET = [0, -2, 0];
const body = (model.elements ?? []).filter(element =>
    element.type === 'mesh' && element.export !== false
        && !element.name?.startsWith('DP__')
        && element.name !== 'SEAT_POSITION'
);

if (body.length === 0) {
    throw new Error('The model has no exportable cockpit mesh elements.');
}

function rotate(point, rotation = [0, 0, 0]) {
    let [x, y, z] = point;
    const [rx, ry, rz] = rotation.map(value => value * Math.PI / 180.0);

    let cosine = Math.cos(rx);
    let sine = Math.sin(rx);
    [y, z] = [y * cosine - z * sine, y * sine + z * cosine];

    cosine = Math.cos(ry);
    sine = Math.sin(ry);
    [x, z] = [x * cosine + z * sine, -x * sine + z * cosine];

    cosine = Math.cos(rz);
    sine = Math.sin(rz);
    [x, y] = [x * cosine - y * sine, x * sine + y * cosine];

    return [x, y, z];
}

function worldPoint(element, point) {
    const rotated = rotate(point, element.rotation);
    const origin = element.origin ?? [0, 0, 0];
    return [rotated[0] + origin[0], rotated[1] + origin[1], rotated[2] + origin[2]];
}

function normalFor(points) {
    const a = points[0];
    const b = points[1];
    const c = points[2];
    const ux = b[0] - a[0];
    const uy = b[1] - a[1];
    const uz = b[2] - a[2];
    const vx = c[0] - a[0];
    const vy = c[1] - a[1];
    const vz = c[2] - a[2];
    const nx = uy * vz - uz * vy;
    const ny = uz * vx - ux * vz;
    const nz = ux * vy - uy * vx;
    const length = Math.hypot(nx, ny, nz) || 1.0;
    return [nx / length, ny / length, nz / length];
}

const bounds = {
    min: [Infinity, Infinity, Infinity],
    max: [-Infinity, -Infinity, -Infinity]
};
for (const element of body) {
    for (const point of Object.values(element.vertices ?? {})) {
        const world = worldPoint(element, point);
        for (let axis = 0; axis < 3; axis++) {
            bounds.min[axis] = Math.min(bounds.min[axis], world[axis]);
            bounds.max[axis] = Math.max(bounds.max[axis], world[axis]);
        }
    }
}

const vertices = [];
const texCoords = [];
const normals = [];
const faces = [];
const defaultUvWidth = model.textures?.[0]?.uv_width ?? model.resolution.width;
const defaultUvHeight = model.textures?.[0]?.uv_height ?? model.resolution.height;

for (const element of body) {
    const transformed = new Map();
    for (const [id, point] of Object.entries(element.vertices ?? {})) {
        const world = worldPoint(element, point);
        transformed.set(id, world.map((value, axis) =>
            (value - bounds.min[axis] + MODEL_OFFSET[axis]) / 16.0));
    }

    for (const face of Object.values(element.faces ?? {})) {
        const ids = face.vertices ?? [];
        if (ids.length < 3 || !ids.every(id => transformed.has(id))) {
            continue;
        }

        const points = ids.map(id => transformed.get(id));
        const normal = normalFor(points);
        const indices = [];
        for (const id of ids) {
            const uv = face.uv?.[id] ?? [0, 0];
            vertices.push(transformed.get(id));
            // Blockbench stores UVs from the image's upper-left corner. Its
            // OBJ exporter writes a bottom-left V coordinate; NeoForge then
            // flips it back because the model JSON declares "flip_v": true.
            texCoords.push([
                uv[0] / defaultUvWidth,
                1.0 - uv[1] / defaultUvHeight
            ]);
            normals.push(normal);
            indices.push(vertices.length);
        }
        faces.push(indices);
    }
}

fs.mkdirSync(outputDirectory, {recursive: true});
const lines = [
    '# Generated from EF6324NEW driving desk Blockbench model.',
    'mtllib elcontroller.mtl',
    'o elcontroller',
    'usemtl cockpit'
];
for (const vertex of vertices) lines.push(`v ${vertex.join(' ')}`);
for (const uv of texCoords) lines.push(`vt ${uv.join(' ')}`);
for (const normal of normals) lines.push(`vn ${normal.join(' ')}`);
for (const face of faces) {
    lines.push(`f ${face.map(index => `${index}/${index}/${index}`).join(' ')}`);
}
fs.writeFileSync(path.join(outputDirectory, 'elcontroller.obj'), `${lines.join('\n')}\n`);
fs.writeFileSync(path.join(outputDirectory, 'elcontroller.mtl'), 'newmtl cockpit\nmap_Kd #0\n');

const texture = (model.textures ?? []).find(candidate => candidate.source?.startsWith('data:image/png;base64,'));
if (!texture) {
    throw new Error('The cockpit texture must be embedded as a PNG data URI.');
}
const encodedTexture = texture.source.substring('data:image/png;base64,'.length);
fs.writeFileSync(path.join(outputDirectory, 'elcontroller.png'), Buffer.from(encodedTexture, 'base64'));

console.log(JSON.stringify({
    sourceBounds: bounds,
    modelSize: bounds.max.map((value, axis) => (value - bounds.min[axis]) / 16.0),
    vertices: vertices.length,
    faces: faces.length
}, null, 2));
