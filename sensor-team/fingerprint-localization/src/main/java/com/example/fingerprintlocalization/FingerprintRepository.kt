package com.example.fingerprintlocalization

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val FINGERPRINT_ASSET = "eng5_floor1_wifi_fingerprints.json"

@Serializable
private data class ReferenceRecord(
    val building_id: String,
    val floor: Int,
    val coordinate_system_id: String,
    val unit: String,
    val position: ReferencePosition,
    val wifi_signals: List<ReferenceSignal>,
)

@Serializable
private data class ReferencePosition(val x: Double, val z: Double)

@Serializable
private data class ReferenceSignal(val bssid: String, val rssi: Int)

private val fingerprintJson = Json { ignoreUnknownKeys = true }

internal fun parseFingerprints(content: String): List<Fingerprint> =
    fingerprintJson.decodeFromString<List<ReferenceRecord>>(content)
        .filter {
            it.building_id == "eng5" && it.floor == 1 &&
                it.coordinate_system_id == "eng5_LOCAL_PENDING" && it.unit == "svg-unit" &&
                it.position.x in 0.0..1122.6667 && it.position.z in 0.0..793.62665
        }
        .map { record ->
            Fingerprint(
                SvgPosition(record.position.x, record.position.z),
                record.wifi_signals.map { WifiObservation(it.bssid, it.rssi) },
            )
        }
