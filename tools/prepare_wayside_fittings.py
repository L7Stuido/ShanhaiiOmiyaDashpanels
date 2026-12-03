"""Export independently movable wayside fittings and their four pixel-painted finishes."""
from copy import deepcopy
import json
import math
from itertools import product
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


# A 32 px finish covers eight model units (half a block) in both directions.
# Split at sprite boundaries because Minecraft block-atlas sprites do not wrap.
TILE = 8
SIDE = {"west": (0, 0), "east": (0, 1), "down": (1, 0),
        "up": (1, 1), "north": (2, 0), "south": (2, 1)}
CONTIGUOUS = {"luminous lens", "back plate", "rounded end", "round repeater backing", "triangular shunt backing"}


def intervals(low, high, origin):
    first = math.floor((low-origin)/TILE)+1
    cuts = [origin+n*TILE for n in range(first, math.ceil((high-origin)/TILE))]
    points = [low, *cuts, high]
    return list(zip(points, points[1:]))


def tile_uv(face, low, high, origin):
    # The midpoint identifies the tile even when the upper edge lies on a seam.
    start, end = [], []
    for lo, hi, anchor in zip(low, high, origin):
        tile_start = anchor + TILE*math.floor(((lo+hi)*0.5-anchor)/TILE)
        start.append(round(16*(lo-tile_start)/TILE, 7))
        end.append(round(16*(hi-tile_start)/TILE, 7))
    x, y, z = start
    xx, yy, zz = end
    return {
        "north": [16-xx,16-yy,16-x,16-y], "south": [x,16-yy,xx,16-y],
        "west": [z,16-yy,zz,16-y], "east": [16-zz,16-yy,16-z,16-y],
        "up": [x,z,xx,zz], "down": [x,16-zz,xx,16-z],
    }[face]


def map_faces(elements):
    # Plates assembled from thin strips need one uninterrupted projection.
    backing = [p for p in elements if p.get("name") in CONTIGUOUS]
    shared = [min(p["from"][axis] for p in backing) for axis in range(3)] if backing else None
    mapped = []
    for part in elements:
        low, high = part["from"], part["to"]
        origin = shared if part.get("name") in CONTIGUOUS else low
        axes = [intervals(lo, hi, anchor) for lo, hi, anchor in zip(low, high, origin)]
        for cell in product(*axes):
            start = [lo for lo, hi in cell]
            end = [hi for lo, hi in cell]
            faces = {}
            for side, face in part["faces"].items():
                axis, outer = SIDE[side]
                if cell[axis][outer] != (low,high)[outer][axis]:
                    continue
                faces[side] = {**face, "uv": tile_uv(side,start,end,origin)}
            if faces:
                mapped.append({**part, "from": start, "to": end, "faces": faces})
    return mapped


def export(key, model, elements, variants=True):
    textures = model["textures"]
    parts = map_faces(elements)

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
                # The renderer selects an exact baked length for the top of a pole.
                # Every length starts at the same UV origin as a full block.
                if key == "rung":
                    height = segment[0]["to"][1] - segment[0]["from"][1]
                    segment[0]["from"][1], segment[0]["to"][1] = 0, height
                    export(key, model, segment)
                else:
                    for length in range(1, 17):
                        for part in segment:
                            part["from"][1], part["to"][1] = 0, length
                        name = key if length == 16 else f"{key}_{length}u"
                        export(name, model, segment)
    for colour in ("red","yellow","green","white"):
        lamp = json.loads((MODELS / (colour+".json")).read_text())
        # The three luminous strips are one lens. Use the same projection.
        parts = [{**p,"name":"luminous lens"} for p in lamp["elements"]]
        export(colour, lamp, parts, False)
    panel = json.loads((MODELS / "panel.json").read_text())
    export("panel", panel, panel["elements"])


if __name__ == "__main__":
    main()
