"""Check the wayside UVs and every selectable pole length in a release JAR."""
import json
import math
import struct
import sys
from functools import lru_cache
from zipfile import ZipFile

ROOT = "assets/omiyasignals/"
MODELS = ROOT + "models/block/wayside/fittings/"
AXES = {"north": (0, 1), "south": (0, 1), "east": (2, 1),
        "west": (2, 1), "up": (0, 2), "down": (0, 2)}


def pole_rows(elements):
    """Sample the middle of each horizontal row on the outside of the rod."""
    rows = {}
    for part in elements:
        for side in ("west", "east", "north", "south"):
            if side not in part["faces"]:
                continue
            low, high = part["from"][1], part["to"][1]
            u, v_top, uu, v_bottom = part["faces"][side]["uv"]
            for y in range(int(low), int(high)):
                v = v_bottom + (v_top-v_bottom)*(y+0.5-low)/(high-low)
                rows[part["name"],side,y] = (u,uu,v)
    return rows


def verify(jar):
    @lru_cache(None)
    def model(path):
        return json.loads(jar.read(path))

    @lru_cache(None)
    def image_size(ref):
        namespace, path = ref.split(":")
        data = jar.read(f"assets/{namespace}/textures/{path}.png")
        return struct.unpack(">II", data[16:24])

    files = [path for path in jar.namelist() if path.startswith(MODELS) and path.endswith(".json")]
    assert files, "missing wayside fittings"
    count = 0
    for path in files:
        skin = model(path)
        base = skin
        if "parent" in skin:
            base = model(ROOT+"models/"+skin["parent"].split(":")[1]+".json")
        textures = base["textures"] | skin["textures"]
        for part in base["elements"]:
            size = [hi-lo for lo, hi in zip(part["from"],part["to"])]
            for side, surface in part["faces"].items():
                u, v, uu, vv = surface["uv"]
                width, height = image_size(textures[surface["texture"][1:]])
                a, b = AXES[side]
                # Check the two independent texel densities along the face axes.
                du, dv = abs(uu-u)*width/16, abs(vv-v)*height/16
                label = (path, part.get("name"), side)
                assert du > 0 and dv > 0 and size[a] > 0 and size[b] > 0, label
                assert all(0 <= t <= 16 for t in (u,v,uu,vv)), label
                assert math.isclose(du/size[a], dv/size[b], rel_tol=1e-6), label
                count += 1

    for stem in ("shaft","ladder"):
        whole = pole_rows(model(MODELS+stem+".json")["elements"])
        for height in range(1,16):
            short = pole_rows(model(f"{MODELS}{stem}_{height}u.json")["elements"])
            assert short == {k:v for k,v in whole.items() if k[2]<height}, (stem,height)
    print(f"Verified {count} rendered faces across {len(files)} models and finishes; both pole types match at every length.")


if __name__ == "__main__":
    with ZipFile(sys.argv[1]) as archive:
        verify(archive)
