package com.motioncontroller.service

import android.content.Context

/**
 * First-use acknowledgement for the safety manual.
 *
 * This is an operator acknowledgement, not a safety interlock or proof of competence.
 * It is stored beside (but under a separate key from) the E-STOP latch in backup-excluded safety preferences.
 */
object SafetyManualAcknowledgement {
    private const val PREFS = "motion_controller_safety"
    private const val KEY_ACCEPTED = "safety_manual_accepted"

    fun isAccepted(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ACCEPTED, false)

    fun markAccepted(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ACCEPTED, true)
            .apply()
    }
}
