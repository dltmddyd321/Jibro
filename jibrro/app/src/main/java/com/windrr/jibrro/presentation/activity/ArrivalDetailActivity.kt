package com.windrr.jibrro.presentation.activity

import com.windrr.jibrro.presentation.ui.theme.JibroDisplay
import com.windrr.jibrro.presentation.ui.theme.Signage
import com.windrr.jibrro.presentation.component.LineBadge
import com.windrr.jibrro.presentation.commute.rideColor
import com.windrr.jibrro.domain.commute.TransitMode
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import SubwayLineMap
import com.windrr.jibrro.data.commute.LiveTrack
import com.windrr.jibrro.data.commute.TRACK_STOPS
import com.windrr.jibrro.data.commute.boardingOnRight
import com.windrr.jibrro.data.commute.subwayArrival
import com.windrr.jibrro.data.commute.trackStations
import com.windrr.jibrro.data.commute.trackTrains
import com.windrr.jibrro.domain.repository.StationRepository
import com.windrr.jibrro.domain.state.Result
import com.windrr.jibrro.domain.usecase.GetSubwayArrivalDataUseCase
import com.windrr.jibrro.presentation.commute.LiveTrackCaption
import com.windrr.jibrro.presentation.commute.LiveTrainTrack
import com.windrr.jibrro.presentation.commute.formatArrivalDuration
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.windrr.jibrro.presentation.commute.ArrivalConductor
import com.windrr.jibrro.presentation.commute.ArrivalDetails
import com.windrr.jibrro.presentation.commute.DirectionBadge
import com.windrr.jibrro.presentation.component.ImportantAlertPermissionOverlay
import com.windrr.jibrro.presentation.component.JibrroSubpage
import java.text.DateFormat
import java.util.Date

/** Live train positions for the detail screen, refreshed while the screen is visible. */
internal data class LiveArrival(
    val track: LiveTrack,
    val receivedAt: Long,
    val followedTrain: String?,
    val eta: String?,
    val stopsAway: String?
)

@AndroidEntryPoint
class ArrivalDetailActivity : ComponentActivity() {
    @Inject lateinit var getSubwayArrivals: GetSubwayArrivalDataUseCase
    @Inject lateinit var stationRepository: StationRepository

    private var live by mutableStateOf<LiveArrival?>(null)
    private var liveFailed by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val details = IntentCompat.getSerializableExtra(intent, ArrivalDetails.EXTRA, ArrivalDetails::class.java)
            ?: run { finish(); return }
        enableEdgeToEdge()
        setContent {
            JibrroSubpage("도착 상세", ::finish) { padding ->
                ArrivalDetailContent(details, Modifier.padding(padding), live, liveFailed)
                if (intent.data?.scheme == "jibro") ImportantAlertPermissionOverlay()
            }
        }
        val subwayId = details.subwayId
        val updnLine = details.updnLine
        if (!details.bus && subwayId != null && updnLine != null) {
            lifecycleScope.launch {
                // Only poll while the screen is on screen.
                repeatOnLifecycle(Lifecycle.State.STARTED) {
                    var followed = details.trainNo
                    while (true) {
                        refresh(details, subwayId, updnLine, followed)?.let { followed = it.followedTrain }
                        delay(LIVE_REFRESH_MILLIS)
                    }
                }
            }
        }
    }

    private suspend fun refresh(details: ArrivalDetails, subwayId: String, updnLine: String, followed: String?): LiveArrival? {
        val rows = when (val result = getSubwayArrivals.execute(statnNm = details.stop.removeSuffix("역"))) {
            is Result.Success -> result.data.orEmpty()
            else -> {
                liveFailed = live == null
                return null
            }
        }
        val now = System.currentTimeMillis()
        val trains = trackTrains(rows, details.stop, subwayId, updnLine)
        val stations = withContext(Dispatchers.Default) {
            trackStations(
                stationRepository.getSubwayStations(),
                SubwayLineMap.getNameById(subwayId), details.stop, trains
            )
        }
        // Keep following the opened train; once it has left, follow the next one.
        val followedTrain = followed?.takeIf { id -> trains.any { it.trainNo == id } } ?: trains.firstOrNull()?.trainNo
        val followedRow = rows.firstOrNull { it.btrainNo == followedTrain && it.subwayId == subwayId }
        val arrival = followedRow?.let { subwayArrival(it, now) }
        return LiveArrival(
            track = LiveTrack(stations, trains),
            receivedAt = now,
            followedTrain = followedTrain,
            eta = arrival?.let { it.status ?: it.seconds?.takeIf { s -> s >= 0 }?.let(::formatArrivalDuration) },
            stopsAway = arrival?.stopsAway?.takeIf { it > 0 }?.let { "${it}정거장 전" }
                ?: arrival?.let { "곧 도착" }
        ).also {
            live = it
            liveFailed = false
        }
    }

    private companion object {
        const val LIVE_REFRESH_MILLIS = 20_000L
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ArrivalDetailContent(
    details: ArrivalDetails,
    modifier: Modifier = Modifier,
    live: LiveArrival? = null,
    liveFailed: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        ArrivalConductor()

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (details.bus) "탑승 정류장" else "탑승역",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant
            )
            Text(details.stop, style = MaterialTheme.typography.headlineSmall, fontFamily = JibroDisplay, fontWeight = FontWeight.Bold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LineBadge(details.line, rideColor(if (details.bus) TransitMode.BUS else TransitMode.SUBWAY, details.line))
                DirectionBadge(details.direction)
                if (details.lastTrain) {
                    Surface(shape = RoundedCornerShape(8.dp), color = colors.tertiaryContainer) {
                        Text(
                            "막차", Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (details.subwayId != null && details.updnLine != null && !details.bus) {
            LiveTrackPanel(details, live, liveFailed)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ArrivalMetric("도착까지", live?.eta ?: details.eta ?: "시간 미제공", Modifier.weight(1f), true)
            ArrivalMetric("남은 정거장", live?.stopsAway ?: details.stopsAway ?: "정보 없음", Modifier.weight(1f), false)
        }

        if (!details.destination.isNullOrBlank() || !details.alightingStop.isNullOrBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.outlineVariant),
                color = colors.surface
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    details.destination?.takeIf(String::isNotBlank)?.let { ArrivalFact("행선지", it) }
                    details.alightingStop?.takeIf(String::isNotBlank)?.let {
                        ArrivalFact(if (details.bus) "하차 정류장" else "하차역", it)
                    }
                }
            }
        }

        Text(
            (live?.receivedAt ?: details.fetchedAt)?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)) + " 조회 기준" }
                ?: "조회 시점 기준",
            modifier = Modifier.align(Alignment.End),
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun LiveTrackPanel(details: ArrivalDetails, live: LiveArrival?, failed: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, colors.outlineVariant),
        color = colors.surface
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("다가오는 열차", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            when {
                live != null -> {
                    LiveTrainTrack(
                        track = live.track,
                        receivedAt = live.receivedAt,
                        lineColor = rideColor(TransitMode.SUBWAY, details.line),
                        boardingOnRight = boardingOnRight(details.updnLine),
                        followedTrain = live.followedTrain
                    )
                    LiveTrackCaption(
                        if (live.track.trains.isEmpty()) "${TRACK_STOPS}정거장 안에 오는 열차가 없어요 · 20초마다 갱신"
                        else "실시간 · 20초마다 갱신"
                    )
                }
                failed -> Text("실시간 위치를 불러오지 못했어요.", style = MaterialTheme.typography.bodySmall)
                else -> Text("열차 위치를 불러오는 중…", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun ArrivalMetric(label: String, value: String, modifier: Modifier, primary: Boolean) {
    // Departure-board style panel: dark board, LED-colored pixel digits.
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Signage.NavyDeep,
        contentColor = Signage.SoftSky,
        border = BorderStroke(2.dp, Signage.Navy)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontFamily = JibroDisplay,
                fontWeight = FontWeight.Bold,
                color = if (primary) Signage.SafetyYellow else Signage.Paper
            )
        }
    }
}

@Composable
private fun ArrivalFact(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
    }
}
