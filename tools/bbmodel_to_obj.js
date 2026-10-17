#!/usr/bin/env node

const fs = require('fs');
const path = require('path');

const [input, output, texture] = process.argv.slice(2);
if (!input || !output || !texture) {
    throw new Error('Usage: node tools/bbmodel_to_obj.js <input.bbmodel> <output.obj> <texture-key>');
}

const model = JSON.parse(fs.readFileSync(input, 'utf8'));
const vertices = [];
const texCoords = [];
const normals = [];
const faces = [];

function rotate(point, rotation) {
    let [x, y, z] = point;
    const [rx, ry, rz] = rotation.map(value => value * Math.PI / 180);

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
    const length = Math.hypot(nx, ny, nz) || 1;
    return [nx / length, ny / length, nz / length];
}

for (const element of model.elements ?? []) {
    if (element.type !== 'mesh' || element.export === false) {
        continue;
    }
    const transformed = new Map();
    for (const [id, value] of Object.entries(element.vertices ?? {})) {
        const point = rotate(value, element.rotation ?? [0, 0, 0]);
        const origin = element.origin ?? [0, 0, 0];
        transformed.set(id, [(point[0] + origin[0] + 8) / 16,
            (point[1] + origin[1]) / 16,
            (point[2] + origin[2] + 8) / 16]);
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
            const point = transformed.get(id);
            const uv = face.uv?.[id] ?? [0, 0];
            vertices.push(point);
            texCoords.push([uv[0] / model.resolution.width, uv[1] / model.resolution.height]);
            normals.push(normal);
            indices.push(vertices.length);
        }
        faces.push(indices);
    }
}

const lines = [
    '# Generated from Blockbench free-model JSON.',
    `mtllib ${path.basename(output, '.obj')}.mtl`,
    'o model'
];
for (const vertex of vertices) lines.push(`v ${vertex.join(' ')}`);
for (const uv of texCoords) lines.push(`vt ${uv.join(' ')}`);
for (const normal of normals) lines.push(`vn ${normal.join(' ')}`);
lines.push('usemtl model');
for (const face of faces) lines.push(`f ${face.map(index => `${index}/${index}/${index}`).join(' ')}`);
fs.writeFileSync(output, `${lines.join('\n')}\n`);
fs.writeFileSync(path.join(path.dirname(output), `${path.basename(output, '.obj')}.mtl`),
    `newmtl model\nmap_Kd #${texture}\n`);
