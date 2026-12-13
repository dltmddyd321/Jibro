package com.windrr.jibrro.infrastructure.destination

/** Escalating alert stages while approaching the destination station. */
internal enum class AlertStage {
    /** 3 stations (or 2 km) away: a normal heads-up notification. */
    HEADS_UP,
    /** 2 stations (or 1 km) away: a normal notification plus an earphone announcement. */
    PREPARE,
    /** The next stop is the destination (or 500 m): a repeating alarm and the alarm screen. */
    NEXT_STOP,
    /** At the destination: "arrived", then tracking stops. */
    ARRIVED
}

/**
 * One location fix reduced to what the policy needs. [accuracyMeters] is the fix's horizontal
 * accuracy when known; underground, network fixes can be off by a kilometer or more.
 */
internal data class ApproachFix(
    val distanceMeters: Double,
    val stationsAway: Int?,
    val accuracyMeters: Double? = null
)

/**
 * Decides when each [AlertStage] fires. Stages only escalate and each fires once; a stage
 * re-arms only after the rider clearly moves away again (two stages back, or out of range),
 * so GPS jitter between two bands cannot ring twice.
 */
internal class DestinationAlertPolicy {
    private var reached: AlertStage? = null

    /** True when the rider asked to be woken again on arrival (snooze on the alarm screen). */
    var alarmOnArrival: Boolean = false

    /** True once the rider turned the next-stop alarm off themselves, i.e. they are awake. */
    var nextStopAcknowledged: Boolean = false

    /**
     * The arrival rings the alarm unless the rider already silenced the next-stop alarm. If that
     * alarm was skipped (sparse fixes underground) or timed out unanswered, arrival is the last
     * chance to wake them.
     */
    val ringOnArrival: Boolean get() = alarmOnArrival || !nextStopAcknowledged

    /** Whether the loud next-stop alarm has already rung (or been passed) on this approach. */
    val alarmed: Boolean get() = reached?.let { it >= AlertStage.NEXT_STOP } == true

    fun stageFor(fix: ApproachFix): AlertStage? {
        val distance = fix.distanceMeters
        if (!distance.isFinite() || distance < 0) return null
        val away = fix.stationsAway
        val arrived = distance <= ARRIVED_METERS || (away == 0 && distance <= STATION_ARRIVED_METERS)
        if (arrived) {
            // A fix too rough to place the rider on the platform may wake them, never end the trip.
            val accuracy = fix.accuracyMeters
            return if (accuracy != null && accuracy > MAX_ARRIVAL_ACCURACY) AlertStage.NEXT_STOP else AlertStage.ARRIVED
        }
        val byStations = when (away) {
            0, 1 -> AlertStage.NEXT_STOP
            2 -> AlertStage.PREPARE
            3 -> AlertStage.HEADS_UP
            else -> null
        }
        val byDistance = when {
            distance <= 500 -> AlertStage.NEXT_STOP
            distance <= 1_000 -> AlertStage.PREPARE
            distance <= 2_000 -> AlertStage.HEADS_UP
            else -> null
        }
        // Station counts come from station numbering, which has gaps on some lines (e.g. A042,
        // or K138 → K312), so a wrong large count must never hide what the distance says.
        return listOfNotNull(byStations, byDistance).maxOrNull()
    }

    /** Returns the stage to announce for this fix, or null when nothing new happened. */
    fun update(fix: ApproachFix): AlertStage? {
        val stage = stageFor(fix)
        val previous = reached
        if (stage == null) {
            if (fix.distanceMeters.isFinite() && fix.distanceMeters > RESET_METERS) reached = null
            return null
        }
        if (previous == null) {
            reached = stage
            // Setting a destination while already standing at it is not an arrival.
            return stage.takeUnless { it == AlertStage.ARRIVED }
        }
        return when {
            stage > previous -> stage.also { reached = it }
            previous.ordinal - stage.ordinal >= 2 -> null.also { reached = stage }
            else -> null
        }
    }

    /**
     * Location went quiet (deep tunnel, location turned off) after [lastFix]. Returns true when,
     * at a typical subway pace, the rider is probably one station from the destination by now
     * and the next-stop alarm hasn't rung yet: time to ring a backup alarm.
     */
    fun backupDue(lastFix: ApproachFix, silentMillis: Long): Boolean =
        !alarmed && silentMillis >= backupDelayMillis(lastFix)

    /** Records that a backup alarm rang, so the next real fix doesn't ring the same stage again. */
    fun markBackupRung() {
        reached = maxOf(reached ?: AlertStage.NEXT_STOP, AlertStage.NEXT_STOP)
    }

    companion object {
        private const val ARRIVED_METERS = 250.0
        private const val STATION_ARRIVED_METERS = 400.0
        private const val RESET_METERS = 2_500.0
        /** Fixes rougher than this can't tell "at the platform" from "one station before". */
        const val MAX_ARRIVAL_ACCURACY = 300.0
        /** Typical time between two stations, door to door. */
        const val MILLIS_PER_STATION = 120_000L
        /** Roughly one station per kilometer in Seoul; erring short rings earlier, which is safer. */
        const val METERS_PER_STATION = 1_000.0
        /** Never treat a short gap in fixes as a reason to ring. */
        const val MIN_SILENCE_MILLIS = 90_000L

        /** How long without fixes before the backup alarm rings, from where the rider last was. */
        fun backupDelayMillis(lastFix: ApproachFix): Long {
            val stations = lastFix.stationsAway?.takeIf { it in 0..3 }
                ?: kotlin.math.ceil(lastFix.distanceMeters / METERS_PER_STATION).toInt()
            // Ring one station early, so the rider is up before the doors open.
            return maxOf((stations - 1) * MILLIS_PER_STATION, MIN_SILENCE_MILLIS)
        }
    }
}

/** Spoken announcement for earphone users, styled after subway announcements. */
internal fun announcement(stage: AlertStage, station: String, stationsAway: Int?): String? {
    val name = stationName(station)
    return when (stage) {
        AlertStage.HEADS_UP -> null
        AlertStage.PREPARE -> if (stationsAway != null) "${name}까지 ${koreanCount(stationsAway)} 정거장 남았습니다."
            else "${name}에 가까워지고 있습니다."
        AlertStage.NEXT_STOP -> if (stationsAway == 0) "곧 ${name}에 도착합니다. 내리실 준비를 해 주세요."
            else "다음 역은 ${name}, 내리실 역입니다."
        AlertStage.ARRIVED -> "${name}에 도착했습니다. 문이 닫히기 전에 지금 바로 내리세요."
    }
}

/** Notification title and body for a stage. */
internal fun alertText(stage: AlertStage, station: String, fix: ApproachFix): Pair<String, String> {
    val name = stationName(station)
    val where = fix.stationsAway?.takeIf { it > 0 }?.let { "${it}정거장 전" } ?: distanceLabel(fix.distanceMeters)
    return when (stage) {
        AlertStage.HEADS_UP -> "목적지에 가까워지고 있어요" to "${name}까지 ${where}이에요."
        AlertStage.PREPARE -> "곧 내릴 준비를 하세요" to "${name}까지 ${where}이에요."
        AlertStage.NEXT_STOP -> "다음 역에서 내리세요" to "다음 역은 ${name}이에요."
        AlertStage.ARRIVED -> "${name} 도착! 지금 내리세요" to "문이 닫히기 전에 서둘러 내리세요."
    }
}

/** Progress for the ongoing tracking notification: how much of the trip is done. */
internal data class TripProgress(val done: Int, val total: Int, val label: String)

internal fun tripProgress(fix: ApproachFix, startStations: Int?, startMeters: Double): TripProgress {
    val away = fix.stationsAway
    if (away != null && startStations != null && startStations > 0) {
        val total = maxOf(startStations, away)
        return TripProgress(total - away, total, if (away == 0) "곧 도착" else "${away}정거장")
    }
    val total = maxOf(startMeters, fix.distanceMeters, 1.0)
    val done = ((total - fix.distanceMeters) / total * 100).toInt().coerceIn(0, 100)
    return TripProgress(done, 100, distanceLabel(fix.distanceMeters))
}

internal fun distanceLabel(meters: Double): String = when {
    meters >= 1_000 -> "%.1fkm".format(meters / 1_000)
    else -> "${(meters / 10).toInt() * 10}m"
}

internal fun stationName(name: String) = if (name.endsWith("역")) name else "${name}역"

private fun koreanCount(n: Int) = when (n) {
    1 -> "한"; 2 -> "두"; 3 -> "세"; 4 -> "네"
    else -> n.toString()
}
