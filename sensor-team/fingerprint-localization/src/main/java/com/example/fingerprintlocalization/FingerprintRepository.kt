package com.example.fingerprintlocalization

import android.content.res.AssetManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val FINGERPRINT_ASSET = "eng5_floor1_wifi_fingerprints.json"
internal const val ALLOWLIST_ASSET = "eng5_floor1_wifi_fingerprints.bssid-allowlist.json"

internal data class FingerprintDataset(
    val fingerprints: List<Fingerprint>,
    val allowlist: Set<String>,
)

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
private data class ReferenceSignal(val bssid: String, val rssi: Int, val frequency_mhz: Int? = null)

private val fingerprintJson = Json { ignoreUnknownKeys = true }

internal fun loadFingerprintDataset(assets: AssetManager): FingerprintDataset =
    readFingerprintDataset { name -> assets.open(name).bufferedReader().use { it.readText() } }

internal fun readFingerprintDataset(readAsset: (String) -> String): FingerprintDataset {
    val records = fingerprintJson.decodeFromString<List<ReferenceRecord>>(readAsset(FINGERPRINT_ASSET))
    val entries = fingerprintJson.decodeFromString<List<String>>(readAsset(ALLOWLIST_ASSET))
    val allowlist = entries.toSet()
    val keys = records.flatMap { record -> record.wifi_signals.map { normalizeBssid(it.bssid) } }.toSet()
    require(allowlist.isNotEmpty() && allowlist.size == entries.size &&
        allowlist.all(::isValidBssid) && allowlist == keys) {
        "BSSID allowlist does not match the fingerprint dataset"
    }
    return FingerprintDataset(records.toFingerprints(), allowlist)
}

private fun List<ReferenceRecord>.toFingerprints(): List<Fingerprint> =
    filter {
        it.building_id == "eng5" && it.floor == 1 &&
            it.coordinate_system_id == "eng5_LOCAL_PENDING" && it.unit == "svg-unit" &&
            it.position.x in 0.0..1122.6667 && it.position.z in 0.0..793.62665
    }.map { record ->
        Fingerprint(
            SvgPosition(record.position.x, record.position.z),
            record.wifi_signals.map { WifiObservation(it.bssid, it.rssi, it.frequency_mhz) },
        )
    }
