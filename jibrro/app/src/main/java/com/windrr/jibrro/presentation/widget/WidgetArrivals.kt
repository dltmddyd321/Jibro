package com.windrr.jibrro.presentation.widget

import SubwayLineMap
import android.content.Context
import com.windrr.jibrro.data.commute.Homebound
import com.windrr.jibrro.data.commute.homeboundRows
import com.windrr.jibrro.data.commute.subwayArrival
import com.windrr.jibrro.data.model.RealtimeArrival
import com.windrr.jibrro.domain.commute.Coordinates
import com.windrr.jibrro.domain.state.LocationState
import com.windrr.jibrro.domain.state.Result
import com.windrr.jibrro.infrastructure.LocationHelper
import com.windrr.jibrro.presentation.commute.homeboundNotice
import com.windrr.jibrro.presentation.widget.di.WidgetEntryPoint
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal data class WidgetStop(val name: String, val favorite: Boolean, val point: Coordinates? = null)
internal data class WidgetArrival(
    val line: String,
    val direction: String,
    val destination: String,
    val eta: String?,
    val stops: String?,
    val lastTrain: Boolean,
    val subwayId: String? = null,
    val updnLine: String? = null,
    val trainNo: String? = null
)

internal data class WidgetSnapshot(
    val stop: WidgetStop? = null,
    val stops: List<WidgetStop> = emptyList(),
    val arrivals: List<WidgetArrival> = emptyList(),
    val fetchedAt: Long? = null,
    /** Shown instead of arrivals when the nearest station has no homebound trains to list. */
    val notice: String? = null,
    /** The nearest station is the one by home, so every direction is listed. */
    val nearHome: Boolean = false,
    val loading: Boolean = true,
    val failed: Boolean = false
)

internal class WidgetArrivals(context: Context, private val entryPoint: WidgetEntryPoint) {
    private val location = LocationHelper(context)

    suspend fun stops(): List<WidgetStop> {
        val point = withTimeoutOrNull(1_000) { location.getLastLocationSuspend() }
            ?.let { (lat, lng) -> Coordinates(lat, lng) }?.takeIf { it.isValid }
            ?: (entryPoint.getLastLocationUseCase().invoke() as? LocationState.Available)
                ?.let { Coordinates(it.lat, it.lng) }?.takeIf { it.isValid }
        val closest = point?.let { entryPoint.getClosestStationUseCase().invoke(it.latitude, it.longitude) }
        val favorites = entryPoint.getCheckStationListUseCase().invoke().first()
            .map { it.name }.distinct().sorted()
        return listOfNotNull(closest?.let {
            WidgetStop(it.name, favorite = false, point = Coordinates(it.lat, it.lng).takeIf { point -> point.isValid })
        }) +
            favorites.map { WidgetStop(it, favorite = true) }
    }

    suspend fun arrivals(snapshot: WidgetSnapshot): WidgetSnapshot = coroutineScope {
        val stop = snapshot.stop ?: return@coroutineScope snapshot.copy(loading = false)
        val name = if (stop.name == "서울역") "서울" else stop.name
        // The nearest station only lists trains that lead home; favorites list everything.
        val homebound = if (stop.favorite) null else async { homebound(stop) }
        val result = entryPoint.getSubwayArrivalDataUseCase().execute(statnNm = name)
        val direction = homebound?.await()
        val notice = direction?.let(::homeboundNotice)
        val now = System.currentTimeMillis()
        when {
            notice != null -> snapshot.copy(notice = notice, fetchedAt = now, loading = false)
            result is Result.Success -> {
                val rows = result.data.orEmpty().let { rows ->
                    if (direction is Homebound.Rides) homeboundRows(rows, direction.legs) else rows
                }
                snapshot.copy(
                    arrivals = widgetArrivals(rows, now),
                    nearHome = direction == Homebound.NearHome,
                    fetchedAt = now,
                    loading = false
                )
            }
            else -> snapshot.copy(loading = false, failed = true)
        }
    }

    private suspend fun homebound(stop: WidgetStop): Homebound {
        val home = entryPoint.settingsLocalDataSource().homeLocation.first() ?: return Homebound.NoHome
        val point = stop.point ?: return Homebound.Unavailable("역 위치를 찾지 못해 집 방향을 확인하지 못했어요.")
        return entryPoint.commuteRepository().homebound(stop.name, point, home.point)
    }
}

internal fun widgetArrivals(rows: List<RealtimeArrival>, now: Long): List<WidgetArrival> {
    val valid = rows.mapNotNull { row -> subwayArrival(row, now)?.let { row to it } }.sortedWith(
        compareBy({ (_, arrival) -> arrival.seconds ?: Int.MAX_VALUE }, { (_, arrival) -> arrival.stopsAway ?: Int.MAX_VALUE })
    )
    // Show a train from each direction before listing any additional trains.
    val directions = mutableSetOf<Pair<String, String>>()
    val (leading, others) = valid.partition { (row, _) ->
        directions.add(row.subwayId.orEmpty() to row.updnLine.orEmpty())
    }
    return (leading + others).map { (row, arrival) ->
        val eta = arrival.seconds?.let { seconds ->
            when {
                seconds == 0 -> "곧 도착"
                seconds < 60 -> "${seconds}초"
                seconds % 60 == 0 -> "${seconds / 60}분"
                else -> "${seconds / 60}분 ${seconds % 60}초"
            }
        }
        val direction = when (row.updnLine) {
            "상행" -> "↑ 상행"
            "하행" -> "↓ 하행"
            "내선" -> "↻ 내선"
            "외선" -> "↺ 외선"
            else -> row.updnLine.orEmpty()
        }
        WidgetArrival(
            SubwayLineMap.getNameById(row.subwayId.orEmpty()).ifBlank { "지하철" },
            direction,
            row.bstatnNm.orEmpty().takeIf { it.isNotBlank() }?.plus("행").orEmpty(),
            eta,
            arrival.stopsAway?.takeIf { it > 0 }?.let { "${it}정거장 전" },
            row.lstcarAt == "1",
            subwayId = arrival.subwayId,
            updnLine = arrival.direction,
            trainNo = arrival.trainNo
        )
    }
}
