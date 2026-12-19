package com.example.fingerprintlocalization

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Localization Result from Section 6 of `docs/interfaces/schemas/Data_Specification.md`.
 *
 * [toJson] produces the snake_case JSON contract that the Route and 3D teams consume,
 * for example through `RouteJson.decodeStart()` in `:app`.
 *
 * Until the 1F scale is measured, the eng5 map data uses the draft coordinate system
 * `eng5_LOCAL_PENDING`, whose `x` and `z` are 1F SVG viewBox units rather than meters.
 * [unit] states this explicitly so no consumer mistakes the values for meters. It mirrors
 * the optional `unit` field of the draft Graph and is not one of the required fields.
 */
@Serializable
data class Position(
    @SerialName("building_id") val buildingId: String,
    @SerialName("map_version") val mapVersion: String,
    @SerialName("coordinate_system_id") val coordinateSystemId: String,
    val position: Coordinates,
    /**
     * Normalized score in `0.0..1.0`; larger means a closer fingerprint match.
     * It is not a probability and not a distance error. See [PositionProvider].
     */
    val confidence: Double,
    /** ISO 8601 UTC time of the Wi-Fi scan that produced this result. */
    val timestamp: String,
    val unit: String,
) {
    @Serializable
    data class Coordinates(val x: Double, val z: Double, val floor: Int)

    fun toJson(): String = positionJson.encodeToString(serializer(), this)

    companion object {
        fun fromJson(json: String): Position = positionJson.decodeFromString(serializer(), json)
    }
}

private val positionJson = Json { ignoreUnknownKeys = true }

/** Map data the 1F fingerprint dataset was collected against. */
internal object Floor1Map {
    const val BUILDING_ID = "eng5"
    const val FLOOR = 1
    const val COORDINATE_SYSTEM_ID = "eng5_LOCAL_PENDING"
    const val UNIT = "svg-unit"

    /** `data-map-version` of `data/svg/floor-1.svg` and `data/drafts/floor-1/graph.json`. */
    const val MAP_VERSION = "2026-12-05-eng5-node-dedup-draft1"
}
