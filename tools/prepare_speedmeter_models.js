#!/usr/bin/env node

const fs = require('fs');

const [input, outputBase, outputGlow] = process.argv.slice(2);
if (!input || !outputBase || !outputGlow) {
    throw new Error('Usage: node tools/prepare_speedmeter_models.js <input.json> <base.json> <glow.json>');
}

const model = JSON.parse(fs.readFileSync(input, 'utf8'));
const VANILLA_ROTATIONS = [-45, -22.5, 0, 22.5, 45];

function normalizeRotation(element) {
    if (!element.rotation || VANILLA_ROTATIONS.includes(element.rotation.angle)) {
        return element;
    }

    // Java block models reject arbitrary Blockbench angles. Keep the nearest supported angle.
    const angle = VANILLA_ROTATIONS.reduce((nearest, allowed) =>
        Math.abs(allowed - element.rotation.angle) <= Math.abs(nearest - element.rotation.angle)
            ? allowed
            : nearest
    );
    return {...element, rotation: {...element.rotation, angle}};
}

function elementsForTexture(textureId) {
    const textureReference = `#${textureId}`;
    return (model.elements ?? []).map(normalizeRotation).map(element => {
        const faces = Object.fromEntries(
            Object.entries(element.faces ?? {}).filter(([, face]) => face.texture === textureReference)
        );
        return faces && Object.keys(faces).length > 0 ? {...element, faces} : null;
    }).filter(Boolean);
}

function outputModel(elements, textureId, texture) {
    return {
        ...model,
        textures: {
            [textureId]: texture,
            particle: texture
        },
        elements,
        groups: []
    };
}

fs.writeFileSync(outputBase, `${JSON.stringify(outputModel(
    elementsForTexture(2),
    2,
    'reverser_addon:block/speedmeter_base'
), null, 2)}\n`);

fs.writeFileSync(outputGlow, `${JSON.stringify(outputModel(
    elementsForTexture(1),
    1,
    'reverser_addon:block/speedmeter_base_glow'
), null, 2)}\n`);
