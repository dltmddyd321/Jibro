package com.windrr.jibrro.infrastructure.destination

import com.windrr.jibrro.data.model.SubwayStation
import com.windrr.jibrro.util.distanceInMeters

/** Where the rider is relative to the destination on one subway line. */
internal data class LinePosition(
    val line: String,
    val nearestStation: String,
    val nearestStationMeters: Double,
    val stationsAway: Int
)

/** A parsed station number such as "827", "K225" or the branch code "211-1". */
internal data class StationCode(val prefix: String, val number: Int, val branch: Int) {
    companion object {
        private val pattern = Regex("""^([A-Za-z]*)(\d+)(?:-(\d+))?$""")

        fun parse(code: String): StationCode? {
            val match = pattern.matchEntire(code.trim()) ?: return null
            val (prefix, number, branch) = match.destructured
            return StationCode(prefix.uppercase(), number.toInt(), branch.toIntOrNull() ?: 0)
        }
    }
}

/** Lines whose main stations form a loop, keyed by line name, with their station-number range. */
private val circularLines = mapOf("2호선" to 201..243)

/**
 * Stations between two codes on the same line, using station numbering
 * (consecutive numbers are adjacent stations). Returns null when the codes are on
 * differently numbered sections, where numbering says nothing about distance.
 */
internal fun stationsBetween(line: String, from: String, to: String): Int? {
    val a = StationCode.parse(from) ?: return null
    val b = StationCode.parse(to) ?: return null
    if (a.prefix != b.prefix) return null
    val loop = circularLines[line]
    fun mainGap(x: Int, y: Int): Int {
        val direct = kotlin.math.abs(x - y)
        return if (loop != null && x in loop && y in loop) minOf(direct, loop.count() - direct) else direct
    }
    return when {
        a.branch == 0 && b.branch == 0 -> mainGap(a.number, b.number)
        a.number == b.number -> kotlin.math.abs(a.branch - b.branch)
        else -> mainGap(a.number, b.number) + a.branch + b.branch
    }
}

/**
 * Locates the rider on each line that serves the destination and keeps the line whose
 * nearest station is closest to the rider (the line they are most likely riding).
 * Returns null when no station of those lines is within [maxStationMeters].
 */
internal fun locateOnLine(
    latitude: Double,
    longitude: Double,
    destinationName: String,
    stations: List<SubwayStation>,
    maxStationMeters: Double = 800.0
): LinePosition? = stations
    .filter { it.name == destinationName }
    .mapNotNull { destination ->
        val nearest = stations.asSequence()
            .filter { it.line == destination.line }
            .map { it to distanceInMeters(latitude, longitude, it.lat, it.lng) }
            .minByOrNull { it.second }
            ?.takeIf { it.second <= maxStationMeters } ?: return@mapNotNull null
        val away = stationsBetween(destination.line, nearest.first.fr_code, destination.fr_code)
            ?: return@mapNotNull null
        LinePosition(destination.line, nearest.first.name, nearest.second, away)
    }
    .minWithOrNull(compareBy<LinePosition> { it.nearestStationMeters }.thenBy { it.stationsAway })
