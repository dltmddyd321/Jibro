package com.windrr.jibrro.debug

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.windrr.jibrro.data.model.Destination
import com.windrr.jibrro.domain.commute.Coordinates
import com.windrr.jibrro.domain.usecase.GetStationListUseCase
import com.windrr.jibrro.domain.usecase.SetDestinationUseCase
import com.windrr.jibrro.infrastructure.LocationForegroundService
import com.windrr.jibrro.infrastructure.destination.AlertStage
import com.windrr.jibrro.presentation.activity.DestinationAlarmActivity
import com.windrr.jibrro.infrastructure.destination.DestinationAlarmState
import com.windrr.jibrro.infrastructure.destination.SimulatedLocations
import com.windrr.jibrro.infrastructure.destination.StationCode
import com.windrr.jibrro.infrastructure.syncDestinationAlert
import com.windrr.jibrro.util.Action
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Debug-only driver for scripts/alert-harness.sh. Picks a destination station, then feeds fake
 * positions station by station along the real line so the service runs every alert stage.
 *
 * adb shell am start -n com.windrr.jibrro/.debug.AlertHarnessActivity \
 *   --es scenario stations|distance|snooze|speaker|skipped|silent|earphones --es station 모란 --es line 8호선 --ei from 5 --ei stepMs 1500
 */
class AlertHarnessActivity : ComponentActivity() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Deps {
        fun setDestination(): SetDestinationUseCase
        fun stations(): GetStationListUseCase
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "Jibro alert harness"; setPadding(48, 160, 48, 48) })
        val scenario = intent.getStringExtra("scenario") ?: "stations"
        val stationName = intent.getStringExtra("station") ?: "모란"
        val line = intent.getStringExtra("line") ?: "8호선"
        val from = intent.getIntExtra("from", 5)
        val stepMs = intent.getIntExtra("stepMs", 1500).toLong()
        val holdMs = intent.getIntExtra("holdMs", 8000).toLong()

        if (scenario == "screen") {
            // Just show the alarm screen (no service, no sound) to check how it looks.
            val stage = if (intent.getStringExtra("stage") == "ARRIVED") AlertStage.ARRIVED else AlertStage.NEXT_STOP
            DestinationAlarmState.ringing.value = stage
            startActivity(DestinationAlarmActivity.intent(this, stationName, stage))
            finish()
            return
        }
        val deps = EntryPoints.get(applicationContext, Deps::class.java)
        val app = applicationContext
        running?.cancel()
        running = scope.launch {
            try {
                val all = deps.stations()()
                val target = all.first { it.line == line && it.name == stationName }
                val code = StationCode.parse(target.fr_code)!!
                val route = all.filter { it.line == line }
                    .mapNotNull { s -> StationCode.parse(s.fr_code)?.let { s to it } }
                    .filter { (_, c) -> c.prefix == code.prefix && c.branch == 0 && c.number in (code.number - from)..code.number }
                    .sortedBy { it.second.number }
                    .map { it.first }
                check(route.size >= 2) { "not enough stations before $stationName on $line" }
                log("scenario=$scenario route=${route.joinToString(">") { it.name }}")

                SimulatedLocations.points.resetReplayCache()
                SimulatedLocations.ignoreStations.value = scenario == "distance"
                SimulatedLocations.forceSpeaker.value = scenario == "speaker"
                SimulatedLocations.forceEarphones.value = scenario == "earphones"
                SimulatedLocations.active.value = true
                deps.setDestination()(Destination(target.bldn_id, target.name, target.lat, target.lng))
                app.syncDestinationAlert(Destination(target.bldn_id, target.name, target.lat, target.lng))
                delay(2_500)

                val stops = route.map { Coordinates(it.lat, it.lng) }
                val points = when (scenario) {
                    "distance" -> straightApproach(stops.first(), Coordinates(target.lat, target.lng))
                    // Underground gap: three stations out, then straight onto the platform.
                    "skipped" -> listOf(stops[stops.size - 4], stops.last())
                    // Location stops two stations out; the backup alarm must ring on its own.
                    "silent" -> stops.dropLast(2)
                    else -> stops
                }
                for (point in points) {
                    SimulatedLocations.points.emit(point)
                    delay(stepMs)
                    val ringing = DestinationAlarmState.ringing.value
                    if (ringing == AlertStage.NEXT_STOP) {
                        log("holding at NEXT_STOP for ${holdMs}ms")
                        delay(holdMs)
                        if (scenario == "snooze") command(Action.ACTION_SNOOZE_ALARM) else command(Action.ACTION_DISMISS_ALARM)
                        delay(1_000)
                    }
                }
                if (scenario == "silent") {
                    log("location quiet, waiting for the backup alarm")
                    val rang = withTimeoutOrNull(240_000) { DestinationAlarmState.ringing.first { it == AlertStage.NEXT_STOP } }
                    log(if (rang != null) "backup alarm observed" else "no backup alarm")
                    delay(holdMs)
                    command(Action.ACTION_DISMISS_ALARM)
                    delay(1_000)
                    command(Action.ACTION_STOP_SERVICE)
                }
                // Arrival alarm (snooze scenario) waits for the script to probe, then is dismissed.
                if (withTimeoutOrNull(5_000) { DestinationAlarmState.ringing.first { it == AlertStage.ARRIVED } } != null) {
                    log("holding at ARRIVED for ${holdMs}ms")
                    delay(holdMs)
                    command(Action.ACTION_DISMISS_ALARM)
                }
                delay(9_000)
                log("scenario done")
            } catch (error: Exception) {
                log("scenario failed: $error")
            } finally {
                SimulatedLocations.active.value = false
                SimulatedLocations.ignoreStations.value = false
                SimulatedLocations.forceSpeaker.value = false
                SimulatedLocations.forceEarphones.value = false
            }
        }
    }

    private fun command(action: String) {
        log("command $action")
        applicationContext.startService(Intent(applicationContext, LocationForegroundService::class.java).setAction(action))
    }

    /** Eight evenly spaced points from [from] to [to], ending exactly on the destination. */
    private fun straightApproach(from: Coordinates, to: Coordinates) = (0..8).map { i ->
        val t = i / 8.0
        Coordinates(from.latitude + (to.latitude - from.latitude) * t, from.longitude + (to.longitude - from.longitude) * t)
    }

    private fun log(message: String) = Log.i("JibroHarness", message)

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var running: Job? = null
    }
}
