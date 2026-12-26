package com.motioncontroller.service

import android.content.Context

/**
 * First-use acknowledgement for the safety manual.
 *
 * This is an operator acknowledgement, not a safety interlock or proof of competence.
 * The E-STOP latch remains in the separate backup-excluded safety preference file.
 */
object SafetyManualAcknowledgement {
    private const val PREFS = "motion_controller"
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
