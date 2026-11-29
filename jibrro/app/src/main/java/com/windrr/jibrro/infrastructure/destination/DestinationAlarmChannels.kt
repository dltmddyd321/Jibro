package com.windrr.jibrro.infrastructure.destination

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build

/**
 * Channels for the "next stop" alarm. Channel sound can't change after creation, so there are
 * two: a loud alarm-stream channel, and a vibration-only one used while earphones are connected
 * (an alarm-stream sound would also blast from the speaker in a quiet subway car; the earphones
 * get a spoken announcement instead).
 */
internal object DestinationAlarmChannels {
    const val LOUD = "destination_alarm_loud"
    const val QUIET = "destination_alarm_earphones"
    val VIBRATION = longArrayOf(0, 900, 400, 900, 400, 900)

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(LOUD, "도착 알람", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "내릴 역 직전에 알람 소리와 진동으로 깨워요. 무음 모드에서도 울려요."
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                enableVibration(true)
                vibrationPattern = VIBRATION
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(QUIET, "도착 알람 (이어폰 연결 중)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "이어폰을 쓰는 동안에는 스피커 소리 대신 진동과 음성 안내로 알려요."
                setSound(null, null)
                enableVibration(true)
                vibrationPattern = VIBRATION
            }
        )
    }
}
