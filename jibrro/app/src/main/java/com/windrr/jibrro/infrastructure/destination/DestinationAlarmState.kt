package com.windrr.jibrro.infrastructure.destination

import kotlinx.coroutines.flow.MutableStateFlow

/** The alarm currently ringing, so the alarm screen can close itself when it is silenced elsewhere. */
internal object DestinationAlarmState {
    val ringing = MutableStateFlow<AlertStage?>(null)
}
