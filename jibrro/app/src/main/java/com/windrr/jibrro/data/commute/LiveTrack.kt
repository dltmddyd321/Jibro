package com.windrr.jibrro.data.commute

import com.windrr.jibrro.data.model.RealtimeArrival
import com.windrr.jibrro.data.model.SubwayStation

/** How many stations before the boarding station the live track shows. */
internal const val TRACK_STOPS = 4

/**
 * A train approaching the boarding station.
 * [position] is how many stations away it is: 0 = at the boarding station, 1.0 = at the previous
 * station, values in between = running between the two.
 */
internal data class TrackTrain(
    val trainNo: String,
    val position: Float,
    val terminal: String?,
    val etaSeconds: Int?,
    val lastTrain: Boolean,
    /** Station the train is at or just left, as reported by the API. */
    val reportedStation: String?
)

internal data class LiveTrack(
    /** Station names indexed by stops away: [0] is the boarding station. Null = unknown. */
    val stations: List<String?>,
    val trains: List<TrackTrain>
)

private val stopsPattern = Regex("""\[?(\d+)\]?\s*번째\s*전역""")

/** Where [row]'s train is, in stations away from the boarding station, or null if it can't be placed. */
internal fun trackPosition(row: RealtimeArrival): Float? {
    val fromMessage = stopsPattern.find(row.arvlMsg2.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
    val fromOrder = row.ordkey.orEmpty().takeIf { it.length >= 5 }?.substring(2, 5)?.toIntOrNull()
    return when (row.arvlCd) {
        "1" -> 0f // 도착
        "0" -> 0.3f // 진입
        "2" -> null // 출발: already gone
        "3" -> 0.6f // 전역 출발
        "4" -> 1.3f // 전역 진입
        "5" -> 1f // 전역 도착
        else -> (fromMessage ?: fromOrder?.takeIf { it > 0 })?.toFloat()
    }
}

/**
 * Trains on [subwayId] heading [updnLine] toward [station] that are within [TRACK_STOPS] stations,
 * nearest first.
 */
internal fun trackTrains(
    rows: List<RealtimeArrival>,
    station: String,
    subwayId: String,
    updnLine: String
): List<TrackTrain> {
    val boarding = normalizedStation(station)
    return rows.asSequence()
        .filter { it.subwayId == subwayId && it.updnLine.orEmpty().trim() == updnLine }
        .filter { normalizedStation(it.statnNm) == boarding }
        .mapNotNull { row ->
            val position = trackPosition(row)?.takeIf { it <= TRACK_STOPS + 0.4f } ?: return@mapNotNull null
            TrackTrain(
                trainNo = row.btrainNo.orEmpty().ifBlank { "${row.ordkey}" },
                position = position,
                terminal = row.bstatnNm.orEmpty().takeIf(String::isNotBlank),
                etaSeconds = row.barvlDt.orEmpty().toIntOrNull()?.takeIf { it > 0 },
                lastTrain = row.lstcarAt == "1",
                reportedStation = row.arvlMsg3.orEmpty().takeIf(String::isNotBlank)
            )
        }
        .distinctBy { it.trainNo }
        .sortedBy { it.position }
        .toList()
}

private val lineNoise = Regex("""[\s·–-]""")
private fun normalizedLine(name: String) = name.replace(lineNoise, "")
private val codePattern = Regex("""^([A-Z]*)(\d+)$""")

/**
 * Names of the boarding station and the [TRACK_STOPS] stations before it.
 *
 * The line order comes from the station codes in the station list (e.g. K213, K214). Which way
 * along that order the trains come from is learned from the trains themselves: a train reported
 * at station X, N stations away, must be N codes away from the boarding station. If the trains
 * disagree, or no train confirms the direction, only the stations reported by trains are named.
 */
internal fun trackStations(
    stations: List<SubwayStation>,
    lineName: String,
    boardingStation: String,
    trains: List<TrackTrain>
): List<String?> {
    val names = MutableList<String?>(TRACK_STOPS + 1) { null }
    names[0] = boardingStation.removeSuffix("역")

    // Exact reports from trains standing at a station.
    val reported = trains.mapNotNull { train ->
        val stop = train.position.takeIf { it == kotlin.math.floor(it) }?.toInt() ?: return@mapNotNull null
        train.reportedStation?.let { stop to it }
    }

    val line = normalizedLine(lineName)
    val sequence = stations.filter { normalizedLine(it.line) == line }
        .mapNotNull { station ->
            codePattern.matchEntire(station.fr_code)?.destructured?.let { (prefix, number) ->
                Triple(prefix, number.toInt(), station.name)
            }
        }
    val boarding = normalizedStation(boardingStation)
    val here = sequence.firstOrNull { normalizedStation(it.third) == boarding }
    if (here != null) {
        val ordered = sequence.filter { it.first == here.first }.sortedBy { it.second }.distinctBy { it.second }
        val index = ordered.indexOf(here)
        val circular = line == "2호선" && here.first.isEmpty()
        fun at(offset: Int): String? {
            val target = index + offset
            return when {
                circular -> ordered[((target % ordered.size) + ordered.size) % ordered.size].third
                target in ordered.indices -> ordered[target].third
                else -> null
            }
        }
        val votes = reported.filter { it.first > 0 }.mapNotNull { (stop, name) ->
            val station = normalizedStation(name)
            when (station) {
                at(stop)?.let(::normalizedStation) -> 1
                at(-stop)?.let(::normalizedStation) -> -1
                else -> 0
            }
        }
        val sign = votes.distinct().singleOrNull()?.takeIf { it != 0 }
        if (sign != null) for (stop in 1..TRACK_STOPS) names[stop] = at(sign * stop)
    }
    reported.forEach { (stop, name) -> if (stop in 1..TRACK_STOPS) names[stop] = normalizedStation(name) }
    return names
}

/** Up / inner-loop trains are drawn arriving at the right edge, down / outer-loop at the left. */
internal fun boardingOnRight(updnLine: String?): Boolean = updnLine == "상행" || updnLine == "내선"
