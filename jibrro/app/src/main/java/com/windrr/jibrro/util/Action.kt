package com.windrr.jibrro.util

object Action {
    const val ACTION_STOP_SERVICE = "ACTION_STOP_SERVICE"
    /** Silence the ringing destination alarm but keep tracking until arrival. */
    const val ACTION_DISMISS_ALARM = "ACTION_DISMISS_ALARM"
    /** Silence the alarm and ring again on arrival. */
    const val ACTION_SNOOZE_ALARM = "ACTION_SNOOZE_ALARM"
}
