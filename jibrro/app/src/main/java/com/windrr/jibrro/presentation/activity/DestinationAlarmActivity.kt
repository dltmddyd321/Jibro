package com.windrr.jibrro.presentation.activity

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.windrr.jibrro.infrastructure.LocationForegroundService
import com.windrr.jibrro.infrastructure.destination.AlertStage
import com.windrr.jibrro.infrastructure.destination.DestinationAlarmState
import com.windrr.jibrro.infrastructure.destination.stationName
import com.windrr.jibrro.presentation.commute.AlarmConductor
import com.windrr.jibrro.presentation.component.PlatformEdge
import com.windrr.jibrro.presentation.ui.theme.JibroDisplay
import com.windrr.jibrro.presentation.ui.theme.JibrroTheme
import com.windrr.jibrro.presentation.ui.theme.Signage
import com.windrr.jibrro.util.Action

/** Full-screen "get off at the next stop" alarm, shown over the lock screen. */
class DestinationAlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        render(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render(intent)
    }

    private fun render(intent: Intent) {
        val station = intent.getStringExtra(EXTRA_STATION).orEmpty()
        val stage = intent.getStringExtra(EXTRA_STAGE)?.let { runCatching { AlertStage.valueOf(it) }.getOrNull() }
            ?: AlertStage.NEXT_STOP
        setContent {
            JibrroTheme {
                LaunchedEffect(Unit) {
                    // Closed from the notification or by arrival: nothing left to show.
                    DestinationAlarmState.ringing.collect { if (it == null) finish() }
                }
                AlarmScreen(
                    station = station,
                    stage = stage,
                    onDismiss = { send(Action.ACTION_DISMISS_ALARM) },
                    onSnooze = { send(Action.ACTION_SNOOZE_ALARM) }
                )
            }
        }
    }

    private fun send(action: String) {
        startService(Intent(this, LocationForegroundService::class.java).setAction(action))
        finish()
    }

    companion object {
        private const val EXTRA_STATION = "station"
        private const val EXTRA_STAGE = "stage"

        internal fun intent(context: Context, station: String, stage: AlertStage): Intent =
            Intent(context, DestinationAlarmActivity::class.java)
                .putExtra(EXTRA_STATION, station)
                .putExtra(EXTRA_STAGE, stage.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}

@Composable
private fun AlarmScreen(station: String, stage: AlertStage, onDismiss: () -> Unit, onSnooze: () -> Unit) {
    val arrived = stage == AlertStage.ARRIVED
    Column(
        Modifier.fillMaxSize().background(Signage.NavyDeep).systemBarsPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            if (arrived) "ARRIVED" else "NEXT STOP",
            color = Signage.SafetyYellow,
            fontFamily = JibroDisplay,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp
        )
        AlarmConductor(arrived)
        // Station nameplate, like the sign over the platform.
        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = Signage.Paper,
            contentColor = Signage.NavyDeep
        ) {
            Column {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(if (arrived) "도착 · 지금 내리세요" else "다음 역", fontWeight = FontWeight.SemiBold)
                    Text(
                        stationName(station),
                        fontFamily = JibroDisplay,
                        fontWeight = FontWeight.Bold,
                        fontSize = 44.sp,
                        textAlign = TextAlign.Center
                    )
                }
                PlatformEdge()
            }
        }
        Text(
            if (arrived) "문이 닫히기 전에\n지금 바로 내리세요!" else "다음 역에서 내려요. 미리 문 쪽으로 이동해 주세요.",
            color = if (arrived) Signage.SafetyYellow else Signage.Paper,
            fontSize = if (arrived) 24.sp else 16.sp,
            fontWeight = if (arrived) FontWeight.Bold else FontWeight.Normal,
            lineHeight = if (arrived) 32.sp else 22.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.weight(1f))
        Button(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().height(64.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Signage.SafetyYellow, contentColor = Signage.OnSafetyYellow)
        ) {
            Text("알람 끄기", fontFamily = JibroDisplay, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        }
        if (!arrived) {
            OutlinedButton(
                onClick = onSnooze,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                border = BorderStroke(1.5.dp, Signage.SoftSky),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Signage.SoftSky)
            ) {
                Text("도착하면 다시 깨워 주세요", fontWeight = FontWeight.Bold)
            }
        }
    }
}
