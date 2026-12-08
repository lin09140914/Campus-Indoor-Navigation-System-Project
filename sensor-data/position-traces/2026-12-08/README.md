# Engineering Building 5 positioning traces — 2026-12-08

These 11 CSV files were exported from the Sensor Team app on an ASUS phone and copied from `Download/senor data`. The original filenames and file contents are preserved. All 11 requests recorded a successful 1F position estimate.

Each file is one positioning request. Rows share a `request_id` and `started_at_utc`:

| `row_type` | Contents |
| --- | --- |
| `result` | Success or failure, scan counts, and estimated `u`/`v` coordinates. |
| `raw` | Observed Wi-Fi BSSID and RSSI in dBm. |
| `normalized` | Standardized Wi-Fi signal values (`z_score`). |
| `neighbor` | Ranked fingerprint matches, overlap, score, and weight. |

The `u` and `v` values are first-floor SVG viewBox coordinates (`x` and `z` in the localization result), not metres or independently measured ground-truth positions. These traces are field observations for replay and analysis; the fingerprint dataset used by the app is stored separately at `sensor-data/wifi-fingerprint/raw/eng5_floor1_wifi_fingerprints.json`.
