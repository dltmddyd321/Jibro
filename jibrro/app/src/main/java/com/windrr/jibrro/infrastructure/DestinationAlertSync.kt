package com.windrr.jibrro.infrastructure

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import com.windrr.jibrro.data.model.Destination
import com.windrr.jibrro.presentation.widget.DestinationAlertWidget

/**
 * Starts or stops destination tracking to match the saved destination, then refreshes the
 * destination widget. Call it from any foreground screen that can change the destination,
 * since a foreground service may only be started while the app is visible.
 */
internal suspend fun Context.syncDestinationAlert(destination: Destination?) {
    val service = Intent(this, LocationForegroundService::class.java)
    if (destination != null && alertPermissions(AlertFeature.DESTINATION).ready) {
        try {
            ContextCompat.startForegroundService(this, service)
        } catch (_: SecurityException) {
            stopService(service)
        } catch (_: IllegalStateException) {
            stopService(service)
        }
    } else {
        stopService(service)
    }
    DestinationAlertWidget().updateAll(this)
}
