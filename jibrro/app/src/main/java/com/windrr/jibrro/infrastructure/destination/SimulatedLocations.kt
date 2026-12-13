package com.windrr.jibrro.infrastructure.destination

import com.windrr.jibrro.domain.commute.Coordinates
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Fake location feed for the debug-only alert harness. Nothing writes to it in release builds,
 * and the service only listens to it when BuildConfig.DEBUG is true.
 */
internal object SimulatedLocations {
    val active = MutableStateFlow(false)
    val points = MutableSharedFlow<Coordinates>(replay = 1, extraBufferCapacity = 32)
    /** Pretend station data is unavailable, to exercise the distance-only fallback. */
    val ignoreStations = MutableStateFlow(false)
    /** Treat earphones as disconnected, to exercise the loud speaker alarm. */
    val forceSpeaker = MutableStateFlow(false)
    /** Treat earphones as connected, to exercise the quiet alarm and its escalation to loud. */
    val forceEarphones = MutableStateFlow(false)
}
