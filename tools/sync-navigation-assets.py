"""Sync the main app with the reviewed map-team bundle and verify checkout/APK parity."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET
import zipfile


ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets/navigation"
BUNDLE = "data/drafts/building/bundle"
# Update this revision deliberately when adopting a new reviewed map-team delivery.
MAP_REVISION = "cba2c5dfaca0f742cf67e7eae68be9f9bb071b76"


def official_files():
    def read(name):
        return subprocess.check_output(
            ["git", "show", f"{MAP_REVISION}:{BUNDLE}/{name}"], cwd=ROOT
        )

    manifest = json.loads(read("manifest.json"))
    files = {}
    for name in ["manifest.json", "validation-report.json", "graph.json",
                 "destinations.json", "floors.pending.json", "node_map.json"]:
        files[name] = read(name)
        doc = json.loads(files[name])
        for field in ("building_id", "map_version"):
            if doc[field] != manifest[field]:
                raise ValueError(f"{name}: {field} mismatch")
    sources = {s["floor"]: s for s in manifest["sources"]}
    for floor in json.loads(files["floors.pending.json"])["floors"]:
        number = floor["floor"]
        name = floor["svg"]
        if name != f"svg/floor-{number}.svg" or name != sources[number]["bundle_svg"]:
            raise ValueError(f"Floor {number}: SVG path mismatch")
        files[name] = read(name)
        svg = ET.fromstring(files[name])
        if (hashlib.sha256(files[name]).hexdigest() != sources[number]["bundle_svg_sha256"]
                or svg.get("data-map-version") != manifest["map_version"]
                or svg.get("data-building-id") != manifest["building_id"]
                or svg.get("data-floor") != str(number)):
            raise ValueError(f"{name}: SVG metadata or SHA-256 mismatch")
    files["viewer.html"] = (ROOT / "3d/viewer.html").read_bytes().replace(b"\r\n", b"\n")
    return manifest["map_version"], files


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify without copying")
    parser.add_argument("--apk", type=Path, help="also verify a built APK, without copying")
    args = parser.parse_args()
    version, files = official_files()
    extras = {p.relative_to(ASSETS).as_posix() for p in ASSETS.rglob("*") if p.is_file()} - files.keys()
    if extras:
        raise SystemExit(f"Unexpected navigation assets: {sorted(extras)}")
    for name, expected in files.items():
        dest = ASSETS / name
        if args.check or args.apk:
            if not dest.is_file() or dest.read_bytes() != expected:
                raise SystemExit(f"Out of sync: {name}")
        else:
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(expected)
    if args.apk:
        prefix = "assets/navigation/"
        with zipfile.ZipFile(args.apk) as apk:
            legacy = {"assets/viewer.html", "assets/graph.json", "assets/destinations.json"}
            if any(n in legacy or n.startswith(("assets/data/svg/", "assets/data/drafts/"))
                   for n in apk.namelist()):
                raise SystemExit("APK contains legacy navigation assets")
            names = [n for n in apk.namelist() if n.startswith(prefix) and not n.endswith("/")]
            if sorted(names) != sorted(prefix + name for name in files):
                raise SystemExit("APK navigation asset list mismatch")
            for name, expected in files.items():
                if apk.read(prefix + name) != expected:
                    raise SystemExit(f"APK content mismatch: {name}")
    print(f"{version}: {len(files)} navigation assets OK")


if __name__ == "__main__":
    main()
