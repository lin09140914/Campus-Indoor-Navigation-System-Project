package com.example.fingerprintlocalization

import kotlin.math.sqrt

internal data class WifiObservation(val bssid: String, val rssi: Int, val frequencyMhz: Int? = null)
internal data class Fingerprint(val position: SvgPosition, val observations: List<WifiObservation>)

private val bssidPattern = Regex("(?:[0-9a-f]{2}:){5}[0-9a-f]{2}")

internal fun normalizeBssid(bssid: String): String = bssid.trim().lowercase()

internal fun isValidBssid(bssid: String): Boolean = bssidPattern.matches(bssid)

private fun strongestSignals(observations: List<WifiObservation>): Map<String, Int> {
    val strongest = mutableMapOf<String, Int>()
    for ((rawBssid, rssi) in observations) {
        val bssid = normalizeBssid(rawBssid)
        if (isValidBssid(bssid) && rssi in -126..-1) {
            strongest[bssid] = maxOf(strongest[bssid] ?: rssi, rssi)
        }
    }
    return strongest
}

internal fun standardize(observations: List<WifiObservation>): Map<String, Double>? =
    standardize(strongestSignals(observations))

private fun standardize(
    strongest: Map<String, Int>,
    onFailure: (String) -> Unit = {},
): Map<String, Double>? {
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
    private val radioGroups = inferRadioGroups(dataset.fingerprints)
    private val references = dataset.fingerprints.mapNotNull { fingerprint ->
        val signals = strongestSignals(fingerprint.observations)
        standardize(signals)
            ?.takeIf { signals.keys.map(::radioGroup).toSet().size >= MIN_COMMON }
            ?.let { Triple(fingerprint.position, signals, it) }
    }
    val hasEnoughReferences get() = references.size >= K

    fun isAllowed(observation: WifiObservation): Boolean = normalizeBssid(observation.bssid) in allowlist

    fun estimate(observations: List<WifiObservation>, report: (MatchDiagnostics) -> Unit = {}): SvgPosition? {
        val signals = strongestSignals(observations.filter(::isAllowed))
        val live = standardize(signals) {
            report(MatchDiagnostics(failure = it))
        } ?: return null
        val qualifying = references.mapNotNull { (position, referenceSignals, reference) ->
            val common = live.keys.intersect(reference.keys)
            val commonGroups = common.groupBy(::radioGroup)
            if (commonGroups.size < MIN_COMMON) return@mapNotNull null
            val zSquaredError = commonGroups.values.sumOf { group ->
                group.map { bssid ->
                    val difference = live.getValue(bssid) - reference.getValue(bssid)
                    difference * difference
                }.average()
            }
            val rssiSquaredError = commonGroups.values.sumOf { group ->
                group.map { bssid ->
                    val difference = signals.getValue(bssid) - referenceSignals.getValue(bssid)
                    (difference * difference).toDouble()
                }.average()
            }
            val unionSize = (live.keys + reference.keys).map(::radioGroup).toSet().size
            val score = sqrt(zSquaredError / commonGroups.size) +
                RSSI_WEIGHT * sqrt(rssiSquaredError / commonGroups.size) / RSSI_SCALE_DB +
                OVERLAP_WEIGHT * (1.0 - commonGroups.size.toDouble() / unionSize)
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

    private fun radioGroup(bssid: String): String = radioGroups[bssid] ?: bssid

    private companion object {
        const val MIN_COMMON = 7
        const val K = 3
        const val RSSI_WEIGHT = 0.25
        const val RSSI_SCALE_DB = 10.0
        const val OVERLAP_WEIGHT = 2.0
    }
}

private fun inferRadioGroups(fingerprints: List<Fingerprint>): Map<String, String> {
    val evidence = mutableMapOf<Triple<String, String, String>, Int>()
    val frequencies = mutableMapOf<String, MutableSet<Int>>()
    for (fingerprint in fingerprints) {
        val bySignature = fingerprint.observations
            .asSequence()
            .map { it.copy(bssid = normalizeBssid(it.bssid)) }
            .filter { isValidBssid(it.bssid) && it.rssi in -126..-1 }
            .filter { it.frequencyMhz != null && it.frequencyMhz > 0 }
            .onEach { frequencies.getOrPut(it.bssid) { mutableSetOf() }.add(checkNotNull(it.frequencyMhz)) }
            .groupBy { observation ->
                val bytes = observation.bssid.split(':')
                // Campus aliases can vary the local bit and the high nibble of the fourth octet.
                val first = bytes[0].toInt(16) and 0xfd
                "${observation.frequencyMhz}:$first:${bytes[1]}:${bytes[2]}:${bytes[3][1]}:${bytes[4]}:${bytes[5]}"
            }
        for ((signature, observations) in bySignature) {
            val strongest = strongestSignals(observations).entries.sortedBy { it.key }
            for ((index, first) in strongest.withIndex()) {
                for (second in strongest.drop(index + 1)) {
                    if (kotlin.math.abs(first.value - second.value) <= 3) {
                        val key = Triple(signature, first.key, second.key)
                        evidence[key] = evidence.getOrDefault(key, 0) + 1
                    }
                }
            }
        }
    }
    val groups = mutableMapOf<String, String>()
    for ((pair, count) in evidence) {
        val (signature, first, second) = pair
        if (count >= 3 && frequencies[first]?.size == 1 && frequencies[second]?.size == 1) {
            groups[first] = signature
            groups[second] = signature
        }
    }
    return groups
}
