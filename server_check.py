"""Run a real headless Fabric dedicated server with the single wok_delight jar to verify custom block config and recipe JSON loading."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parent
VERSION_NAME = "26.4.1-Fabric 0.20.1"
INSTANCE = Path("E:/Game/Minecraft/Fabric") if Path("E:/Game/Minecraft/Fabric/libraries").is_dir() else ROOT.parent / "WokWorkshop-1.3.0/.build_instance"
VERSION = INSTANCE / "versions" / VERSION_NAME
LIBRARIES = INSTANCE / "libraries"

jar_path = ROOT / "dist/wok_delight-3.1.0+26.4.1.jar"
if not jar_path.is_file():
    raise SystemExit(f"Build first: missing {jar_path}")

srv = ROOT / "run-server-check"
if srv.exists():
    shutil.rmtree(srv)
srv.mkdir(parents=True)
mods = srv / "mods"
mods.mkdir()
for dep in sorted((ROOT / "libs").glob("*.jar")):
    shutil.copy2(dep, mods / dep.name)
shutil.copy2(jar_path, mods / jar_path.name)

(srv / "eula.txt").write_text("eula=true\n", encoding="utf-8")
(srv / "server.properties").write_text(
    "online-mode=false\nserver-port=25599\nview-distance=4\nsimulation-distance=4\nmax-tick-time=-1\nmotd=WokCheck\n",
    encoding="utf-8")

# Seed custom cookware config BEFORE startup: extra blocks, repeatable kinds, different interiors.
config_dir = srv / "config/wok_delight"
config_dir.mkdir(parents=True)
seeded = [
    {"id": "wok_delight:wok", "kind": "wok", "interior": "fragments", "sequence": True},
    {"id": "wok_delight:steamer", "kind": "steamer", "interior": "icons", "sequence": False},
    {"id": "wok_delight:iron_wok", "kind": "wok", "interior": "fragments", "sequence": True, "name": "铁锅"},
    {"id": "wok_delight:big_steamer", "kind": "steamer", "interior": "native", "sequence": False, "name": "大蒸锅"}
]
(config_dir / "cookwares.json").write_text(json.dumps(seeded, ensure_ascii=False, indent=2), encoding="utf-8")

# Cross-mod datapack recipe testing any mod item -> any mod item for different cookware kinds.
pack = srv / "world/datapacks/wok_check"
(pack / "data/wok_check/recipe").mkdir(parents=True)
(pack / "pack.mcmeta").write_text(json.dumps({"pack": {"pack_format": 1, "description": "wok check"}}), encoding="utf-8")
custom_recipe = {
    "type": "wok_delight:kitchenware",
    "cookware": "steamer",
    "ingredients": ["farmersdelight:cabbage_leaf", "minecraft:wheat"],
    "result": {"id": "farmersdelight:ratatouille", "count": 2},
    "container": {"id": "minecraft:bowl"},
    "cooking_time": 100
}
(pack / "data/wok_check/recipe/cross_mod.json").write_text(json.dumps(custom_recipe), encoding="utf-8")

metadata = json.loads((VERSION / f"{VERSION.name}.json").read_text(encoding="utf-8-sig"))
classpath = [VERSION / f"{VERSION.name}.jar"]
for library in metadata["libraries"]:
    group, name, version, *classifier = library["name"].split(":")
    jar = LIBRARIES / group.replace(".", "/") / name / version / ("-".join([name, version, *classifier]) + ".jar")
    if jar.exists():
        classpath.append(jar)

log_path = ROOT / "logs/server-check.log"
log_path.parent.mkdir(exist_ok=True)
argfile = srv / "server.args"
argfile.write_text("\n".join([
    f'"{str(p).replace(chr(92), "/")}"' for p in ["-Xmx2G", "-cp", os.pathsep.join(str(p) for p in classpath)]
]) + '\n"' + metadata["mainClass"].replace("KnotClient", "KnotServer").replace("\\", "/") + '"\nnogui\n',
    encoding="utf-8")

# Safer: pass mainClass and nogui as normal argv via an args file with proper quoting.
java_args = ["-Xmx2G", "-cp", os.pathsep.join(str(p) for p in classpath),
             metadata["mainClass"].replace("KnotClient", "KnotServer"), "nogui"]
argfile.write_text("\n".join('"' + a.replace("\\", "/").replace('"', '\\"') + '"' for a in java_args), encoding="utf-8")

with log_path.open("w", encoding="utf-8") as out:
    proc = subprocess.Popen(["java", "@" + str(argfile)], cwd=srv, stdin=subprocess.PIPE,
                            stdout=out, stderr=subprocess.STDOUT, text=True)
    started = time.time()
    ok = False
    try:
        while time.time() - started < 150:
            text = log_path.read_text(encoding="utf-8", errors="replace")
            if "Done (" in text and 'For help, type "help"' in text:
                time.sleep(3)
                proc.stdin.write("stop\n")
                proc.stdin.flush()
                ok = True
                break
            if proc.poll() is not None:
                print(f"Server exited early with code {proc.returncode}; see {log_path}")
                sys.exit(1)
            if any(m in text for m in ("Registry Loading", "Failed to load registries", "Mixin apply failed",
                                       "Could not execute entrypoint", "ExceptionInInitializerError",
                                       "NoClassDefFoundError", "Errors in element")):
                print(f"Server startup error detected; see {log_path}")
                sys.exit(1)
            time.sleep(1)
        code = proc.wait(timeout=30) if proc.poll() is None else proc.returncode
    finally:
        if proc.poll() is None:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(proc.pid)], capture_output=True)

text = log_path.read_text(encoding="utf-8", errors="replace")
if not ok:
    print(f"Server did not reach Done checkpoint; see {log_path}")
    sys.exit(1)

bad_lines = []
for line in text.splitlines():
    if ("ERROR" in line or "Exception" in line or "broken" in line or "Failed to parse" in line) \
            and "Failed to fetch" not in line and "User cache" not in line:
        bad_lines.append(line)

print("Server reached Done and stopped; exit code:", code)
print("Relevant log lines:")
for line in text.splitlines():
    if any(k in line for k in ("wok_delight", "Loaded", "Done (", "cookware", "ratatouille", "recipe")) and "Loading" in line or "Done (" in line:
        print(" ", line[:220])
if bad_lines:
    print("Suspicious lines found:")
    for b in bad_lines[:25]:
        print(" ", b[:250])
    sys.exit(1)
print("Server check PASSED:", log_path)
