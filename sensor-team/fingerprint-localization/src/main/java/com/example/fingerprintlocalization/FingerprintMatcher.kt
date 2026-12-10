package com.example.fingerprintlocalization

import kotlin.math.sqrt

internal data class WifiObservation(val bssid: String, val rssi: Int)
internal data class Fingerprint(val position: SvgPosition, val observations: List<WifiObservation>)

private val bssidPattern = Regex("(?:[0-9a-f]{2}:){5}[0-9a-f]{2}")

internal fun normalizeBssid(bssid: String): String = bssid.trim().lowercase()

internal fun isValidBssid(bssid: String): Boolean = bssidPattern.matches(bssid)

internal fun standardize(
    observations: List<WifiObservation>,
    onFailure: (String) -> Unit = {},
): Map<String, Double>? {
    val strongest = mutableMapOf<String, Int>()
    for ((rawBssid, rssi) in observations) {
        val bssid = normalizeBssid(rawBssid)
        if (isValidBssid(bssid) && rssi in -126..-1) {
            strongest[bssid] = maxOf(strongest[bssid] ?: rssi, rssi)
        }
    }
    if (strongest.isEmpty()) {
        onFailure("NO_VALID_OBSERVATIONS")
        return null
    }
    val mean = strongest.values.average()
    val deviation = sqrt(strongest.values.sumOf { (it - mean) * (it - mean) } / strongest.size)
    if (deviation == 0.0) {
        onFailure("ZERO_VARIANCE")
        return null
    }
    return strongest.mapValues { (_, rssi) -> (rssi - mean) / deviation }
}

internal data class FingerprintNeighbor(val position: SvgPosition, val overlap: Int, val score: Double) {
    val weight get() = 1.0 / (score + 0.1)
}

internal data class MatchDiagnostics(
    val normalized: Map<String, Double>? = null,
    val qualifyingCount: Int? = null,
    val neighbors: List<FingerprintNeighbor> = emptyList(),
    val failure: String? = null,
)

internal class FingerprintMatcher(dataset: FingerprintDataset) {
    private val allowlist = dataset.allowlist
    private val references = dataset.fingerprints.mapNotNull { fingerprint ->
        standardize(fingerprint.observations)
            ?.takeIf { it.size >= MIN_COMMON }
            ?.let { fingerprint.position to it }
    }
    val hasEnoughReferences get() = references.size >= K

    fun isAllowed(observation: WifiObservation): Boolean = normalizeBssid(observation.bssid) in allowlist

    fun estimate(observations: List<WifiObservation>, report: (MatchDiagnostics) -> Unit = {}): SvgPosition? {
        val live = standardize(observations.filter(::isAllowed)) {
            report(MatchDiagnostics(failure = it))
        } ?: return null
        val qualifying = references.mapNotNull { (position, reference) ->
            val common = live.keys.intersect(reference.keys)
            if (common.size < MIN_COMMON) return@mapNotNull null
            val squaredError = common.sumOf { bssid ->
                val difference = live.getValue(bssid) - reference.getValue(bssid)
                difference * difference
            }
            val unionSize = live.size + reference.size - common.size
            val score = sqrt(squaredError / common.size) + (1.0 - common.size.toDouble() / unionSize)
            FingerprintNeighbor(position, common.size, score)
        }
        val neighbors = qualifying.sortedBy { it.score }.take(K)
        val failure = "INSUFFICIENT_REFERENCE_OVERLAP".takeIf { neighbors.size < K }
        report(MatchDiagnostics(live, qualifying.size, neighbors, failure))
        if (failure != null) return null

        val totalWeight = neighbors.sumOf { it.weight }
        return SvgPosition(
            neighbors.sumOf { it.position.u * it.weight } / totalWeight,
            neighbors.sumOf { it.position.v * it.weight } / totalWeight,
        )
    }

    private companion object {
        const val MIN_COMMON = 4
        const val K = 3
    }
}
