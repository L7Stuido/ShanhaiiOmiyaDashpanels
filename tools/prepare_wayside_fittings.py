"""Export independently movable wayside fittings and their four pixel-painted finishes."""
from copy import deepcopy
import json
from pathlib import Path
import struct
import zlib

ASSETS = Path(__file__).resolve().parents[1] / "src/signals/resources/assets/omiyasignals"
MODELS = ASSETS / "models/block/wayside"
TEXTURES = ASSETS / "textures/block/wayside/fittings"
PREFIX = "omiyasignals:block/wayside/fittings/"

# Enamel, casting, galvanized tube and turned bezel use distinct value ranges.
PALETTES = {
    "hood": ("222a2e", "303c40", "404c4f", "596365"),
    "iron": ("39454a", "4c595d", "637072", "809092"),
    "pole": ("707e80", "879494", "9ca8a6", "b6bdb5"),
    "rim":  ("292f31", "465052", "626a67", "8b9187"),
    "lens": ("13232c", "20363f", "304951", "51686b"),
}
RUST = ("503c34", "754c37", "936344", "ae8057")


def paint(material, wear):
    dark, mid, light, glint = PALETTES[material]
    pixels = [[mid for _ in range(32)] for _ in range(32)]

    def band(x, y, w, h, colour):
        for row in pixels[max(0, y):min(32, y+h)]:
            row[max(0, x):min(32, x+w)] = [colour] * max(0, min(32, x+w)-max(0, x))

    if material == "lens":
        band(0, 19, 32, 13, dark)
        for y in (7, 13, 23, 28):
            band(2, y, 28, 1, light if y < 19 else mid)
        band(5, 4, 13, 2, light)
        band(5, 6, 5, 2, glint)
    elif material == "pole":
        band(1, 0, 7, 32, light)
        band(6, 2, 2, 19, glint)
        band(22, 0, 10, 32, dark)
        band(15, 5, 3, 10, light)
        band(10, 24, 9, 2, light)
        band(21, 15, 3, 5, mid)
    elif material == "rim":
        band(1, 1, 29, 3, light)
        band(1, 4, 3, 21, light)
        band(3, 2, 10, 1, glint)
        band(26, 7, 5, 23, dark)
        band(4, 27, 24, 4, dark)
    else:
        band(0, 0, 32, 2, light)
        band(0, 2, 2, 22, light)
        band(2, 1, 11, 1, glint)
        band(28, 7, 4, 25, dark)
        band(4, 28, 25, 4, dark)
        if material == "iron":
            for x, y in ((3, 4), (24, 23)):
                band(x, y, 4, 4, dark)
                band(x, y, 3, 2, light)
        else:
            band(3, 18, 5, 2, light)

    # Chipped edges expose dark oxide first. Damp seams develop ochre cores
    # and a few narrow gravity streaks as the patch grows.
    if wear:
        sites = [(1, 3), (25, 26), (16, 29), (29, 12), (5, 22)]
        if material == "pole":
            sites = [(4, 27), (20, 30), (27, 9), (14, 19), (0, 5)]
        for i, (x, y) in enumerate(sites[:wear+2]):
            w, h = 2+wear*2+i%2, 1+wear+i%2
            band(x-1, y+1, w+1, max(1,h-1), RUST[0])
            band(x+1, y-1, max(1,w//2), 1, RUST[0])
            for dy in range(h):
                inset = (i+dy)//3 % 2
                width = max(1,w-abs(2*dy-h)//2-inset)
                band(x+inset, y+dy, width, 1, RUST[1])
                if dy < h-1:
                    band(x+inset+1, y+dy, max(1,width-2), 1, RUST[2])
            if wear >= 2:
                band(x+2, y+1, w-3, 1, RUST[3])
                band(x+1, y+h, 1 if wear==2 else 2, 2*wear, RUST[1])
        if wear == 3:
            band(0, 30, 13, 2, RUST[0])
            band(2, 29, 8, 2, RUST[1])
    return pixels


def save_png(name, pixels):
    def chunk(key, payload):
        return struct.pack(">I", len(payload)) + key + payload + struct.pack(">I", zlib.crc32(key+payload))
    rows = b"".join(bytes([0]) + bytes.fromhex("".join(row)) for row in pixels)
    header = struct.pack(">2I5B", 32, 32, 8, 2, 0, 0, 0)
    (TEXTURES / (name+".png")).write_bytes(bytes.fromhex("89504e470d0a1a0a") + chunk(b"IHDR", header)
        + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


def export(key, model, elements, variants=True):
    textures = model["textures"]
    parts = deepcopy(elements)
    for part in parts:
        for face, surface in part["faces"].items():
            material = textures[surface["texture"][1:]].split("/")[-1]
            if material not in PALETTES:
                continue
            if part["name"] in ("rounded end", "back plate", "round repeater backing", "triangular shunt backing") and face in ("north", "south"):
                # Adjacent horizontal slices share a single projection.
                x, y, _ = part["from"]
                xx, yy, _ = part["to"]
                u, uu = (16-xx, 16-x) if face == "north" else (x, xx)
                surface["uv"] = [u, 16-yy/2, uu, 16-y/2]
            else:
                surface["uv"] = [0, 0, 16, 16]

    def skins(wear):
        result = {}
        for slot, path in textures.items():
            name = path.split("/")[-1]
            result[slot] = PREFIX+name+str(0 if name=="lens" else wear) if name in PALETTES else path
        return result

    def save(name, obj):
        (MODELS / "fittings" / (name+".json")).write_text(json.dumps(obj, separators=(",", ":"))+"\n", encoding="utf8")

    save(key, {"textures": skins(0), "elements": parts})
    for wear in range(1, 4) if variants else ():
        save(key+str(wear), {"parent": PREFIX+key, "textures": skins(wear)})


def main():
    TEXTURES.mkdir(exist_ok=True)
    (MODELS / "fittings").mkdir(exist_ok=True)
    for mat in PALETTES:
        for level in range(1 if mat=="lens" else 4):
            save_png(mat+str(level), paint(mat, level))
    for letter in "abcdefgh":
        model = json.loads((MODELS / (letter+".json")).read_text())
        parts = model["elements"]
        support = {"anchor shoe","steel post","ladder rail","ladder rung"}
        export(letter, model, [p for p in parts if p["name"] not in support])
        mount = json.loads((MODELS / (letter+"_hanging.json")).read_text())
        export(letter+"_hanging", mount, mount["elements"])
        if letter == "b":
            export("inventory", model, parts, False)
        if letter == "a":
            export("foot", model, [parts[0]])
            for key, names in (("shaft", ["steel post"]), ("ladder", ["steel post","ladder rail"]), ("rung", ["ladder rung"])):
                segment = [deepcopy(next(p for p in parts if p["name"]==name)) for name in names]
                for p in segment:
                    height = p["to"][1] - p["from"][1] if key=="rung" else 16
                    p["from"][1], p["to"][1] = 0, height
                export(key, model, segment)
    panel = json.loads((MODELS / "panel.json").read_text())
    export("panel", panel, panel["elements"])


if __name__ == "__main__":
    main()
