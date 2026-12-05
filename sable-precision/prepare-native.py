"""Apply the precision fix to the exact Rapier revision used by Sable 2.0.6."""
from pathlib import Path
import subprocess
import sys

sable, rapier = (Path(arg).resolve() for arg in sys.argv[1:])
revision = "38e92f117590862481a53df6fc69a5d893e29186"
if subprocess.check_output(["git", "-C", rapier, "rev-parse", "HEAD"], text=True).strip() != revision:
    raise SystemExit("Unexpected Rapier revision")
subprocess.run(["git", "-C", rapier, "apply", Path(__file__).resolve().with_name("rapier-translation.patch")], check=True)
workspace = sable / "sable_rapier/src/main/rust"
manifest = workspace / "rapier/Cargo.toml"
source = f'git = "https://github.com/ryanhcode/rapier", rev = "{revision}"'
data = manifest.read_text("utf-8")
assert data.count(source) == 1
manifest.write_text(data.replace(source, f'path = "{(rapier / "crates/rapier3d").as_posix()}"'), "utf-8")
lock = workspace / "Cargo.lock"
data = lock.read_text("utf-8")
source = f'source = "git+https://github.com/ryanhcode/rapier?rev={revision}#{revision}"'
assert data.count(source) == 1
lock.write_text(data.replace(source + chr(10), ""), "utf-8")
