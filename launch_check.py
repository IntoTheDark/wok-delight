"""Build the single wok_delight jar, launch a client, verify mod list and scene loading, and always terminate it."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time

ROOT = Path(__file__).resolve().parent
VERSION_NAME = "26.4.1-Fabric 0.20.1"


def resolve_instance(explicit):
    candidates = []
    if explicit:
        candidates.append(Path(explicit))
    if os.environ.get("WOK_INSTANCE"):
        candidates.append(Path(os.environ["WOK_INSTANCE"]))
    candidates += [
        ROOT / ".build_instance",
        Path("E:/Game/Minecraft/Fabric"),
        ROOT.parent / "WokWorkshop-1.3.0" / ".build_instance",
    ]
    for candidate in candidates:
        if (candidate / "versions" / VERSION_NAME / f"{VERSION_NAME}.json").is_file() and (candidate / "libraries").is_dir():
            return candidate.resolve()
    raise SystemExit("Instance not found. Pass --instance <instance root with versions/ and libraries/>.")


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--instance", help="Instance root containing versions/ and libraries/")
parser.add_argument("--skip-build", action="store_true", help="Use existing dist jar without running gradlew build")
args = parser.parse_args()

if not args.skip_build:
    gradlew = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
    env = dict(os.environ)
    env.setdefault("JAVA_HOME", r"D:\CTF\Base\jdk-25")
    subprocess.run([gradlew, "build"], cwd=ROOT, env=env, check=True)

dist_dir = ROOT / "dist"
for f in dist_dir.glob("wok_delight-*.jar"):
    if f.name != "wok_delight-3.1.0+26.4.1.jar":
        f.unlink()
jar_candidates = sorted(dist_dir.glob("wok_delight-3.1.0+26.4.1.jar")) or sorted((ROOT / "build/libs").glob("wok_delight-3.1.0+26.4.1.jar"))
if len(jar_candidates) != 1:
    raise SystemExit(f"Expected exactly one built wok_delight jar, found: {jar_candidates}")

INSTANCE = resolve_instance(args.instance)
VERSION = INSTANCE / "versions" / VERSION_NAME
LIBRARIES = INSTANCE / "libraries"
RUN = ROOT / "run"
LOG = ROOT / "logs/launch-check.log"
RUN.mkdir(parents=True, exist_ok=True)
LOG.parent.mkdir(parents=True, exist_ok=True)

run_mods = RUN / "mods"
run_mods.mkdir(exist_ok=True)
for old_mod in run_mods.glob("*.jar"):
    old_mod.unlink()
for dep in sorted((ROOT / "libs").glob("*.jar")):
    shutil.copy2(dep, run_mods / dep.name)
shutil.copy2(jar_candidates[0], run_mods / jar_candidates[0].name)

installed = sorted(p.name for p in run_mods.glob("*.jar"))
if len(installed) != 5 or any("wok_in_motion" in name for name in installed):
    raise SystemExit(f"Unexpected mods in {run_mods}: {installed}")
print("Test mods folder:", installed)
print("Instance used for versions/libraries/assets:", INSTANCE)
wok_cfg_dir = RUN / "config" / "wok_delight"
wok_cfg_dir.mkdir(parents=True, exist_ok=True)
seeded = [
    {"id": "wok_delight:wok", "kind": "wok", "interior": "fragments", "sequence": True},
    {"id": "wok_delight:steamer", "kind": "steamer", "interior": "icons", "sequence": False},
    {"id": "wok_delight:iron_wok", "kind": "wok", "interior": "fragments", "sequence": True, "name": "铁锅"},
    {"id": "wok_delight:big_steamer", "kind": "steamer", "interior": "native", "sequence": False, "name": "大蒸锅"}
]
(wok_cfg_dir / "cookwares.json").write_text(json.dumps(seeded, ensure_ascii=False, indent=2), encoding="utf-8")

metadata = json.loads((VERSION / f"{VERSION.name}.json").read_text(encoding="utf-8-sig"))
classpath = [VERSION / f"{VERSION.name}.jar"]
for library in metadata["libraries"]:
    group, name, version, *classifier = library["name"].split(":")
    jar = LIBRARIES / group.replace(".", "/") / name / version / ("-".join([name, version, *classifier]) + ".jar")
    if jar.exists():
        classpath.append(jar)

args_line = [
    "-Xmx2G",
    "-Dstdout.encoding=UTF-8",
    "-Dstderr.encoding=UTF-8",
    "-Dfabric.log.level=info",
    "-cp", os.pathsep.join(str(path) for path in classpath),
    metadata["mainClass"],
    "--username", "WokStartupCheck",
    "--version", VERSION.name,
    "--gameDir", str(RUN),
    "--assetsDir", str(INSTANCE / "assets"),
    "--assetIndex", metadata["assets"],
    "--uuid", "00000000000000000000000000000000",
    "--accessToken", "0",
    "--clientId", "0",
    "--xuid", "0",
    "--userType", "msa",
    "--versionType", "release",
]
argfile = RUN / "launch.args"
argfile.write_text("\n".join('"' + str(arg).replace('\\', '/').replace('"', '\\"') + '"' for arg in args_line), encoding="utf-8")

with LOG.open("w", encoding="utf-8") as output:
    process = subprocess.Popen(["java", "@" + str(argfile)], cwd=RUN, stdout=output, stderr=subprocess.STDOUT)
    started = time.time()
    try:
        while time.time() < started + 120:
            code = process.poll()
            text = LOG.read_text(encoding="utf-8", errors="replace") if LOG.exists() else ""
            if code is not None:
                print(f"Client exited with code {code}; see {LOG}")
                sys.exit(1)
            if any(marker in text for marker in ("Could not execute entrypoint", "Mixin apply failed",
                                                 "Failed to start Minecraft", "ModResolutionException",
                                                 "DuplicateModException", "InvalidMixinException",
                                                 "Scene library error", "is broken:")):
                print(f"Startup, mixin, entrypoint or scene failure found; see {LOG}")
                sys.exit(1)
            if "Missing model for variant: 'Block{wok_delight:" in text:
                print(f"Custom cookware block has missing variant models; see {LOG}")
                sys.exit(1)
            if " Diegesis scenes, " in text:
                import re
                m = re.search(r"Loaded (\d+) Diegesis scenes", text)
                if "\n\t- wok_delight " not in text or "wok_in_motion" in text:
                    print(f"Expected only wok_delight in the mod list and no wok_in_motion; see {LOG}")
                    sys.exit(1)
                if m is None or int(m.group(1)) < 32:
                    print(f"Expected at least 32 Diegesis scenes (both wok and cookware scenes); see {LOG}")
                    sys.exit(1)
                for line in text.splitlines():
                    if "Diegesis scenes," in line or "\t- wok_delight " in line:
                        print(line)
                print("ClientModInitializer and scene resource reload passed; stopping test client.")
                break
            time.sleep(1)
        else:
            print(f"Startup did not reach Diegesis scene loading within 120 seconds; see {LOG}")
            sys.exit(1)
    finally:
        if process.poll() is None:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(process.pid)], capture_output=True)
print(LOG)
