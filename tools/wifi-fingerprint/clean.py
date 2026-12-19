"""Remove infrequently observed BSSIDs from a Wi-Fi fingerprint dataset."""

import argparse
from collections import Counter, defaultdict
import hashlib
import json
from pathlib import Path
import tempfile


DATA_DIR = Path(__file__).resolve().parents[2] / "sensor-data" / "wifi-fingerprint"
OUTPUT_DIR = DATA_DIR / "raw"
DEFAULT_INPUT = DATA_DIR / "eng5_floor1_wifi_fingerprints_org.json"
DEFAULT_OUTPUT_NAME = "eng5_floor1_wifi_fingerprints.json"
RULE_VERSION = "1.2.0"
MAX_REMOVED_SCAN_COUNT = 2


def bssid_key(signal):
    return signal["bssid"].strip().casefold()


def coordinate_key(scan):
    position = scan.get("position")
    if not isinstance(position, dict):
        return None
    floor = scan.get("floor")
    x, z = position.get("x"), position.get("z")
    if any(type(value) not in (int, float) for value in (floor, x, z)):
        return None
    building = scan.get("building_id")
    coordinate_system = scan.get("coordinate_system_id")
    if any(value is not None and not isinstance(value, str) for value in (building, coordinate_system)):
        return None
    return building, coordinate_system, floor, x, z


def scan_counts(scans):
    if not isinstance(scans, list):
        raise ValueError("Expected a top-level array of scans")
    counts = Counter()
    coordinate_counts = defaultdict(Counter)
    for scan_index, scan in enumerate(scans, 1):
        signals = scan.get("wifi_signals") if isinstance(scan, dict) else None
        if not isinstance(signals, list):
            raise ValueError(f"Scan {scan_index} must have a wifi_signals array")
        keys = set()
        for signal_index, signal in enumerate(signals, 1):
            bssid = signal.get("bssid") if isinstance(signal, dict) else None
            if not isinstance(bssid, str) or not bssid.strip():
                raise ValueError(f"Scan {scan_index}, signal {signal_index} needs a nonempty BSSID")
            keys.add(bssid_key(signal))
        counts.update(keys)
        coordinate = coordinate_key(scan)
        if coordinate is not None:
            coordinate_counts[coordinate].update(keys)
    return counts, coordinate_counts


def filter_scans(scans, counts, coordinate_counts):
    processed = []
    retained = set()
    retained_by_coordinate = {coordinate: set() for coordinate in coordinate_counts}
    for scan in scans:
        coordinate = coordinate_key(scan)
        local_counts = coordinate_counts.get(coordinate)
        signals = []
        for signal in scan["wifi_signals"]:
            bssid = bssid_key(signal)
            if counts[bssid] <= MAX_REMOVED_SCAN_COUNT:
                continue
            if local_counts is not None and local_counts[bssid] <= MAX_REMOVED_SCAN_COUNT:
                continue
            signals.append(signal)
            retained.add(bssid)
            if coordinate is not None:
                retained_by_coordinate[coordinate].add(bssid)
        processed.append({**scan, "wifi_signals": signals})
    return processed, retained, retained_by_coordinate


def summarize(scans, bssid_count):
    return {
        "scans": len(scans),
        "bssids": bssid_count,
        "observations": sum(len(scan["wifi_signals"]) for scan in scans),
    }


def json_bytes(value):
    return (json.dumps(value, ensure_ascii=False, indent=2, allow_nan=False) + "\n").encode("utf-8")


def publish(path, content):
    temporary = tempfile.NamedTemporaryFile(dir=path.parent, delete=False)
    temporary_path = Path(temporary.name)
    try:
        with temporary:
            temporary.write(content)
        temporary_path.replace(path)
    finally:
        temporary_path.unlink(missing_ok=True)


def clean(input_path, output_dir):
    source = input_path.resolve()
    original = DEFAULT_INPUT.resolve()
    output_name = DEFAULT_OUTPUT_NAME if source == original else input_path.name
    output = output_dir / output_name
    manifest_path = output.with_suffix(".manifest.json")
    allowlist_path = output.with_suffix(".bssid-allowlist.json")
    targets = [path.resolve() for path in (output, manifest_path, allowlist_path)]
    if len(set(targets)) != len(targets) or any(
        target in (source, original) for target in targets
    ):
        raise ValueError("Outputs must be distinct and must not overwrite raw input")

    source_bytes = source.read_bytes()
    scans = json.loads(source_bytes)
    counts, coordinate_counts = scan_counts(scans)
    processed, retained, retained_by_coordinate = filter_scans(scans, counts, coordinate_counts)
    processed_bytes = json_bytes(processed)
    allowlist_bytes = json_bytes(sorted(retained))
    manifest = json_bytes({
        "cleaning_rule_version": RULE_VERSION,
        "max_removed_scan_count": MAX_REMOVED_SCAN_COUNT,
        "source_file": input_path.name,
        "source_sha256": hashlib.sha256(source_bytes).hexdigest(),
        "output_file": output.name,
        "output_sha256": hashlib.sha256(processed_bytes).hexdigest(),
        "allowlist_file": allowlist_path.name,
        "allowlist_sha256": hashlib.sha256(allowlist_bytes).hexdigest(),
        "before": summarize(scans, len(counts)),
        "after": summarize(processed, len(retained)),
    })
    output_dir.mkdir(parents=True, exist_ok=True)
    publish(output, processed_bytes)
    publish(allowlist_path, allowlist_bytes)
    publish(manifest_path, manifest)
    print(f"Coordinate points: {len(retained_by_coordinate)}")
    for (building, coordinate_system, floor, x, z), bssids in retained_by_coordinate.items():
        print(f"Building {building}, coordinate system {coordinate_system}, "
              f"floor {floor}, (x={x}, z={z}): {len(bssids)} APs")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, default=DEFAULT_INPUT, help="Raw fingerprint JSON file")
    parser.add_argument("--output-dir", type=Path, default=OUTPUT_DIR, help="Output directory")
    args = parser.parse_args()
    try:
        clean(args.input, args.output_dir)
    except (OSError, ValueError) as error:
        parser.exit(1, f"Error: {error}\n")


if __name__ == "__main__":
    main()
