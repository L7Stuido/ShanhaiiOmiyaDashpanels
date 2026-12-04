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

# Individual chips are drawn with a few oxide and exposed-metal pixels.
# Their placement follows the fittings: galvanized shaft foot, casting seams,
# enamel lips and retaining rings. The black face stays legible at a distance.
PALETTES = {
    "hood": ("20282b","293136","323b3f","455051"),
    "iron": ("41494a","535d5d","64706e","828b84"),
    "pole": ("697575","828e8d","949f9a","a6ada4"),
    "rim":  ("282d2e","384143","4a5453","62706f"),
    "lens": ("111d23","1d3038","2e454d","455b60"),
}
# The first two forms are hairline chips; larger forms have a broken rim and a
# dark core. Each letter is a deliberate cluster, with transparent gaps.
CHIPS = (
    ("..ee", ".oi.", "e..."),
    ("....e.", "..ee..", ".ooi..", "eo...."),
    ("...eee..", ".eei.i..", "eiooo...", ".doo.e..", "..o....."),
    ("......ee.", "...eeii..", "..eiooi.e", "eiiodoi..", ".oddoi...", "..oo.....", "..i......"),
    ("....eee....", "..ee..iie..", ".eiooio..e.", "eiodddoii..", ".iooddooe..", "..ei.ooi...", "......o...."),
)
SITES = {
    "hood": ((63,7),(2,38),(36,63),(58,47),(17,2),(7,55),(31,29),(49,17)),
    "iron": ((61,62),(3,15),(45,50),(11,58),(23,29),(2,42),(55,22),(32,5)),
    "pole": ((62,59),(1,53),(58,50),(5,63),(29,60),(3,44),(16,56),(61,39)),
    "rim":  ((61,63),(3,5),(52,58),(7,40),(31,2),(2,54),(17,54),(59,18)),
}
OXIDE = {
    "hood": ("323331","453b34","605045","70716a"),
    "iron": ("464543","615046","795e4b","858379"),
    "pole": ("62645c","766458","8a6d56","a29c88"),
    "rim":  ("353736","48403a","68574b","747970"),
}


def paint(material, wear):
    dark, mid, light, glint = PALETTES[material]
    pixels = [[mid]*64 for _ in range(64)]

    def stroke(y, x0, x1, colour):
        if 0 <= y < 64:
            for x in range(max(0,x0), min(64,x1)):
                pixels[y][x] = colour

    def wash(a,b,amount):
        return "".join(f"{round(int(a[i:i+2],16)*(1-amount)+int(b[i:i+2],16)*amount):02x}" for i in (0,2,4))

    # Broad, closely spaced values stay quiet behind the lamps. Galvanizing
    # uses short facets; the enamel has a satin edge and a smooth centre.
    if material == "lens":
        for y in range(64):
            stroke(y,0,64,wash(light,dark,.30+.65*y/63))
        for y in (11,23,36,51):
            stroke(y,2,61,wash(light,mid,.5))
        stroke(7,4,17,glint)
    else:
        for y in range(64):
            for x in range(64):
                facet = math.sin((x+3*y//5)/7)*math.cos((y-x//4)/11)
                value = .08*facet + (.12 if material=="pole" and x%31<6 else 0)
                pixels[y][x] = wash(mid,light if value>0 else dark,abs(value))
        for y,x,n in ((4,4,13),(17,39,6),(36,8,9),(54,47,12),(60,12,5)):
            stroke(y,x,x+n,wash(mid,light,.17 if material=="pole" else .12))
        if material=="pole":
            for y,x in ((8,19),(22,46),(39,11),(51,37)):
                for dy,n in enumerate((2,5,7,5,2)):
                    stroke(y+dy,x-dy//2,x+n,wash(mid,light,.22))
        else:
            stroke(0,2,17,wash(mid,glint,.40))
            stroke(63,40,62,wash(mid,dark,.40))
    if not wear:
        return pixels

    shadow, oxide, patina, exposed = OXIDE[material]
    colours = {"d":shadow,"o":oxide,"i":patina,"e":exposed}
    if material=="pole":
        # Water collects at the shoe. A broken tide mark wraps around the tube;
        # most of the original zinc remains visible even on a heavily worn pole.
        contour=(0,2,5,4,1,3,4,6,8,7,4,2,1,2,1,0,1,3,5,3,2,1,0,2,3,2,1,2,4,7,6,3)
        for x in range(64):
            rise=contour[x//2]
            depth=max(0,(rise+wear*2)*(wear-1)//2)
            for y in range(64-depth,64):
                edge=y-(64-depth)
                tone=patina if edge<2 and (x//3)%3 else oxide
                pixels[y][x]=wash(pixels[y][x],tone,.48 if edge<1 else .79)
            if depth and x%9 in (1,2,3):
                stroke(63-depth,x,x+1,wash(mid,exposed,.7))
    for i,(cx,cy) in enumerate(SITES[material][:(2,5,8)[wear-1]]):
        shape = CHIPS[min(4,wear-1+(i%3))] if wear>1 else CHIPS[i%2]
        for dy,row in enumerate(shape):
            for dx,ink in enumerate(row):
                if ink!=".":
                    x=cx+dx-len(row)//2
                    y=cy+dy-len(shape)//2
                    if 0<=x<64 and 0<=y<64:
                        pixels[y][x]=colours[ink]
        if wear>=2 and i in (0,2,4):
            # A tapered rain stain is subtler than the chipped edge that feeds it.
            for dy in range(2,2+wear*2):
                y=cy+dy
                if 0<=cx<64 and y<64:
                    pixels[y][cx]=wash(pixels[y][cx],oxide,.31-.023*dy)
    return pixels


def save_png(name, pixels):
    def chunk(key, payload):
        return struct.pack(">I", len(payload)) + key + payload + struct.pack(">I", zlib.crc32(key+payload))
    rows = b"".join(bytes([0]) + bytes.fromhex("".join(row)) for row in pixels)
    header = struct.pack(">2I5B", 64, 64, 8, 2, 0, 0, 0)
    (TEXTURES / (name+".png")).write_bytes(bytes.fromhex("89504e470d0a1a0a") + chunk(b"IHDR", header)
        + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


# A 64 px finish covers 16 model units in both directions.
# Split at sprite boundaries because Minecraft block-atlas sprites do not wrap.
TILE = 16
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


def number_hardware(model):
    # Blockbench dimensions are in sixteenths. The plaque centre is at Y=9.
    source = Path(__file__).parent / "blockbench/wayside/number_mount.bbmodel"
    cubes = json.loads(source.read_text(encoding="utf8"))["elements"]
    slots = {path.split("/")[-1]: "#"+slot for slot,path in model["textures"].items() if slot!="particle"}

    def fitting(name, low, high, material="iron"):
        return {"name": name, "from": low, "to": high,
                "faces": {side: {"texture": slots[material]} for side in SIDE}}

    bracket = [fitting(p["name"],p["from"],p["to"]) for p in cubes]
    export("number_mount",model,bracket)
    for width in (4,7,11):
        export("number_face_"+str(width),model,[
            fitting("enamel number plate",[8-width/2,7.9,4.18],[8+width/2,10.1,4.52],"hood")])
    export("indicator_arm",model,[fitting("indicator outrigger",[7.57,14.8,6.5],[8.43,15.8,8.94])])
    for size in (1,2,4,8,16):
        export("indicator_rail_"+str(size),model,[fitting("indicator carrier",[7.7,0,7.7],[8.3,size,8.2])])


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
        fixed = {"hanging bracket", "gantry clamp"}
        export(letter+"_hanging", mount, [p for p in mount["elements"] if p["name"] not in fixed])
        if letter == "a":
            hardware = [deepcopy(p) for p in mount["elements"] if p["name"] in fixed]
            bracket = next(p for p in hardware if p["name"] == "hanging bracket")
            origin = bracket["from"][1]
            for part in hardware:
                for corner in ("from", "to"):
                    part[corner][1] = round(part[corner][1]-origin, 6)
            export("hanging_mount", mount, hardware)
            for length in (1,2,4,8,16):
                bracket["to"][1] = length
                export(f"hanging_rod_{length}u", mount, [bracket])
        if letter == "b":
            export("inventory", model, parts, False)
        if letter == "a":
            export("foot", model, [parts[0]])
            number_hardware(model)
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
