package com.windrr.jibrro.infrastructure

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.glance.appwidget.updateAll
import com.windrr.jibrro.BuildConfig
import com.windrr.jibrro.R
import com.windrr.jibrro.data.model.Destination
import com.windrr.jibrro.domain.commute.Coordinates
import com.windrr.jibrro.domain.usecase.GetDestinationUseCase
import com.windrr.jibrro.domain.usecase.GetStationListUseCase
import com.windrr.jibrro.domain.usecase.SetDestinationUseCase
import com.windrr.jibrro.infrastructure.destination.AlertStage
import com.windrr.jibrro.infrastructure.destination.ApproachFix
import com.windrr.jibrro.infrastructure.destination.ArrivalAnnouncer
import com.windrr.jibrro.infrastructure.destination.DestinationAlarmChannels
import com.windrr.jibrro.infrastructure.destination.DestinationAlarmState
import com.windrr.jibrro.infrastructure.destination.DestinationAlertPolicy
import com.windrr.jibrro.infrastructure.destination.SimulatedLocations
import com.windrr.jibrro.infrastructure.destination.TripProgress
import com.windrr.jibrro.infrastructure.destination.alertText
import com.windrr.jibrro.infrastructure.destination.announcement
import com.windrr.jibrro.infrastructure.destination.locateOnLine
import com.windrr.jibrro.infrastructure.destination.stationName
import com.windrr.jibrro.infrastructure.destination.tripProgress
import com.windrr.jibrro.presentation.activity.DestinationAlarmActivity
import com.windrr.jibrro.presentation.activity.MainActivity
import com.windrr.jibrro.presentation.widget.DestinationAlertWidget
import com.windrr.jibrro.util.Action.ACTION_DISMISS_ALARM
import com.windrr.jibrro.util.Action.ACTION_SNOOZE_ALARM
import com.windrr.jibrro.util.Action.ACTION_STOP_SERVICE
import com.windrr.jibrro.util.distanceInMeters
import dagger.hilt.android.AndroidEntryPoint
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Tracks the rider toward the destination station and escalates alerts:
 * 3 stations → notification, 2 stations → notification + earphone announcement,
 * next stop → repeating alarm + full-screen alarm, arrival → "arrived" and auto stop.
 */
@AndroidEntryPoint
class LocationForegroundService : Service() {
    @Inject lateinit var locationHelper: LocationHelper
    @Inject lateinit var getDestination: GetDestinationUseCase
    @Inject lateinit var setDestination: SetDestinationUseCase
    @Inject lateinit var getStations: GetStationListUseCase

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitoring: Job? = null
    private var clearing: Job? = null
    private var policy: DestinationAlertPolicy? = null
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var announcerInstance: ArrivalAnnouncer? = null
    private val announcer: ArrivalAnnouncer
        get() = announcerInstance ?: ArrivalAnnouncer(this).also { announcerInstance = it }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannels()
        startForeground(TRACKING_NOTIFICATION, trackingNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SERVICE -> finishTrip()
            ACTION_DISMISS_ALARM -> silenceAlarm(snooze = false)
            ACTION_SNOOZE_ALARM -> silenceAlarm(snooze = true)
            else -> startMonitoring()
        }
        return if (intent?.action == ACTION_STOP_SERVICE) START_NOT_STICKY else START_STICKY
    }

    private fun startMonitoring() {
        if (monitoring?.isActive == true || clearing?.isActive == true) return
        monitoring = scope.launch {
            try {
                getDestination().distinctUntilChanged().collectLatest { destination ->
                    notifications.cancel(DESTINATION_NOTIFICATION)
                    cancelAlarm()
                    when {
                        destination != null -> track(destination)
                        // finishTrip() cleared it and stops the service itself once the widget is refreshed.
                        clearing?.isActive == true -> Unit
                        else -> stopSelf()
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Log.w(TAG, "tracking stopped", error)
                stopSelf()
            }
        }
    }

    private suspend fun track(destination: Destination) {
        val tripPolicy = DestinationAlertPolicy().also { policy = it }
        val stations = withContext(Dispatchers.IO) { runCatching { getStations() }.getOrDefault(emptyList()) }
        var startStations: Int? = null
        var startMeters: Double? = null
        var shown: TripProgress? = null
        Log.i(TAG, "tracking ${destination.name} with ${stations.size} stations")
        locationUpdates().collect { point ->
            val distance = distanceInMeters(point.latitude, point.longitude, destination.latitude, destination.longitude)
            val position = if (BuildConfig.DEBUG && SimulatedLocations.ignoreStations.value) null
                else locateOnLine(point.latitude, point.longitude, destination.name, stations)
            val fix = ApproachFix(distance, position?.stationsAway)
            if (BuildConfig.DEBUG) Log.i(TAG, "fix distance=${distance.toInt()} stationsAway=${fix.stationsAway} line=${position?.line}")

            if (startMeters == null) startMeters = distance
            fix.stationsAway?.let { away -> startStations = maxOf(startStations ?: 0, away) }
            val progress = tripProgress(fix, startStations, startMeters ?: distance)
            if (progress != shown) {
                shown = progress
                notifications.notify(TRACKING_NOTIFICATION, trackingNotification(destination.name, progress))
            }
            tripPolicy.update(fix)?.let { stage -> onStage(stage, destination, fix, tripPolicy) }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun locationUpdates(): Flow<Coordinates> =
        if (!BuildConfig.DEBUG) locationHelper.preciseLocationUpdates()
        else SimulatedLocations.active.flatMapLatest { simulated ->
            if (simulated) SimulatedLocations.points else locationHelper.preciseLocationUpdates()
        }

    private fun onStage(stage: AlertStage, destination: Destination, fix: ApproachFix, tripPolicy: DestinationAlertPolicy) {
        Log.i(TAG, "stage=$stage station=${destination.name} stationsAway=${fix.stationsAway}")
        val canNotify = alertPermissions(AlertFeature.DESTINATION).notifications
        when (stage) {
            AlertStage.HEADS_UP, AlertStage.PREPARE -> {
                if (canNotify) postStageNotification(stage, destination, fix)
                if (stage == AlertStage.PREPARE) announce(stage, destination, fix)
            }
            AlertStage.NEXT_STOP -> {
                announce(stage, destination, fix)
                if (canNotify) ringAlarm(stage, destination, fix)
            }
            AlertStage.ARRIVED -> {
                val spoken = announce(stage, destination, fix)
                if (tripPolicy.alarmOnArrival && canNotify) {
                    ringAlarm(stage, destination, fix)
                    // Don't keep tracking forever if nobody silences the arrival alarm.
                    scope.launch {
                        delay(ALARM_TIMEOUT_MS)
                        if (DestinationAlarmState.ringing.value == AlertStage.ARRIVED) silenceAlarm(snooze = false)
                    }
                } else {
                    if (canNotify) postArrivedNotification(destination, fix)
                    // Let the arrival announcement finish before the service (and its TTS) stops.
                    finishTrip(delayMs = if (spoken) ANNOUNCEMENT_GRACE_MS else 0L)
                }
            }
        }
    }

    /** Returns true when the announcement went to earphones. */
    private fun announce(stage: AlertStage, destination: Destination, fix: ApproachFix): Boolean {
        val text = announcement(stage, destination.name, fix.stationsAway) ?: return false
        val spoken = if (BuildConfig.DEBUG && SimulatedLocations.forceSpeaker.value) false else announcer.announce(text)
        Log.i(TAG, "announcement stage=$stage earphones=$spoken")
        return spoken
    }

    private fun postStageNotification(stage: AlertStage, destination: Destination, fix: ApproachFix) {
        val (title, text) = alertText(stage, destination.name, fix)
        val notification = NotificationCompat.Builder(this, AlertFeature.DESTINATION.channelId)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setContentIntent(openApp())
            .addAction(0, "알림 끄기", serviceAction(ACTION_STOP_SERVICE, 1))
            .setAutoCancel(true)
            .build()
        notifications.notify(DESTINATION_NOTIFICATION, notification)
    }

    private fun postArrivedNotification(destination: Destination, fix: ApproachFix) {
        val (title, text) = alertText(AlertStage.ARRIVED, destination.name, fix)
        notifications.notify(
            ARRIVED_NOTIFICATION,
            NotificationCompat.Builder(this, AlertFeature.DESTINATION.channelId)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_stat_train)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .setTimeoutAfter(10 * 60_000L)
                .build()
        )
    }

    /** A repeating alarm with a full-screen alarm screen (over the lock screen when allowed). */
    private fun ringAlarm(stage: AlertStage, destination: Destination, fix: ApproachFix) {
        val earphones = !(BuildConfig.DEBUG && SimulatedLocations.forceSpeaker.value) && announcer.earphonesConnected()
        val channel = if (earphones) DestinationAlarmChannels.QUIET else DestinationAlarmChannels.LOUD
        val (title, text) = alertText(stage, destination.name, fix)
        val screen = PendingIntent.getActivity(
            this, 2, DestinationAlarmActivity.intent(this, destination.name, stage),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, channel)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(screen, true)
            .setContentIntent(screen)
            .setTimeoutAfter(ALARM_TIMEOUT_MS)
            .addAction(0, "알람 끄기", serviceAction(ACTION_DISMISS_ALARM, 3))
        if (stage == AlertStage.NEXT_STOP) builder.addAction(0, "도착하면 다시", serviceAction(ACTION_SNOOZE_ALARM, 4))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setVibrate(DestinationAlarmChannels.VIBRATION)
            if (!earphones) builder.setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioManager.STREAM_ALARM)
        }
        val notification = builder.build().apply { flags = flags or Notification.FLAG_INSISTENT }
        notifications.notify(ALARM_NOTIFICATION, notification)
        DestinationAlarmState.ringing.value = stage
        Log.i(TAG, "alarm stage=$stage channel=$channel fullScreenAllowed=${canUseFullScreen()}")
    }

    private fun silenceAlarm(snooze: Boolean) {
        val ringing = DestinationAlarmState.ringing.value
        cancelAlarm()
        if (snooze) policy?.alarmOnArrival = true
        Log.i(TAG, "alarm silenced stage=$ringing snooze=$snooze")
        // Silencing the arrival alarm ends the trip; if the service had died meanwhile, there is
        // nothing to track either.
        if (ringing == AlertStage.ARRIVED || monitoring?.isActive != true) finishTrip()
    }

    private fun cancelAlarm() {
        notifications.cancel(ALARM_NOTIFICATION)
        DestinationAlarmState.ringing.value = null
    }

    /** Clears the destination, refreshes the widget and stops tracking. */
    private fun finishTrip(delayMs: Long = 0L) {
        Log.i(TAG, "finish requested delayMs=$delayMs alreadyClearing=${clearing?.isActive == true}")
        if (clearing?.isActive == true) return
        clearing = scope.launch {
            try {
                if (delayMs > 0) delay(delayMs)
                setDestination(null)
                DestinationAlertWidget().updateAll(this@LocationForegroundService)
                Log.i(TAG, "trip finished")
                stopSelf()
            } catch (_: IOException) {
                notifications.notify(TRACKING_NOTIFICATION, trackingNotification(message = "알림을 끄지 못했어요. 다시 시도해 주세요."))
            }
        }
    }

    private fun canUseFullScreen(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || notifications.canUseFullScreenIntent()

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notifications.createNotificationChannel(NotificationChannel(
                TRACKING_CHANNEL, "목적지 위치 확인", NotificationManager.IMPORTANCE_LOW
            ))
        }
        ensureAlertChannels()
        DestinationAlarmChannels.ensure(this)
    }

    /**
     * Ongoing tracking notification. On Android 16 it is a progress-style Live Update that shows
     * the trip like a line map (one point per station) in the status bar and lock screen.
     */
    private fun trackingNotification(
        station: String? = null,
        progress: TripProgress? = null,
        message: String = "선택한 역과의 거리를 확인하고 있어요."
    ): Notification {
        val title = station?.let { "${stationName(it)}까지 ${progress?.label ?: "확인 중"}" } ?: "목적지 알림 사용 중"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && progress != null) {
            val style = Notification.ProgressStyle()
                .setStyledByProgress(true)
                .setProgressSegments(listOf(Notification.ProgressStyle.Segment(progress.total).setColor(LINE_COLOR)))
                .setProgress(progress.done)
                .setProgressTrackerIcon(Icon.createWithResource(this, R.drawable.ic_stat_train))
            if (progress.total in 2..MAX_STATION_POINTS) {
                style.setProgressPoints((1 until progress.total).map { Notification.ProgressStyle.Point(it).setColor(LINE_COLOR) })
            }
            return Notification.Builder(this, TRACKING_CHANNEL)
                .setContentTitle(title)
                .setContentText(message)
                .setSmallIcon(R.drawable.ic_stat_train)
                .setStyle(style)
                .setShortCriticalText(progress.label)
                .setContentIntent(openApp())
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(Notification.Action.Builder(null, "알림 끄기", serviceAction(ACTION_STOP_SERVICE, 1)).build())
                // Asks Android 16 QPR2+ to promote this to a Live Update; older versions ignore it.
                .addExtras(Bundle().apply { putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true) })
                .build()
        }
        return NotificationCompat.Builder(this, TRACKING_CHANNEL)
            .setContentTitle(title)
            .setContentText(message)
            .setSmallIcon(R.drawable.ic_stat_train)
            .apply { progress?.let { setProgress(it.total, it.done, false) } }
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "알림 끄기", serviceAction(ACTION_STOP_SERVICE, 1))
            .build()
    }

    private fun openApp() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun serviceAction(action: String, requestCode: Int) = PendingIntent.getService(
        this, requestCode, Intent(this, LocationForegroundService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    override fun onDestroy() {
        Log.i(TAG, "service destroyed clearingActive=${clearing?.isActive == true}")
        scope.cancel()
        notifications.cancel(DESTINATION_NOTIFICATION)
        cancelAlarm()
        announcerInstance?.shutdown()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private companion object {
        const val TAG = ArrivalAnnouncer.TAG
        const val TRACKING_CHANNEL = "location_channel"
        const val TRACKING_NOTIFICATION = 1
        const val DESTINATION_NOTIFICATION = 1002
        const val ALARM_NOTIFICATION = 1003
        const val ARRIVED_NOTIFICATION = 1004
        const val ALARM_TIMEOUT_MS = 3 * 60_000L
        const val ANNOUNCEMENT_GRACE_MS = 7_000L
        const val MAX_STATION_POINTS = 12
        const val LINE_COLOR = 0xFF1D3557.toInt()
        const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    }
}
