package com.motioncontroller.ui.model

/**
 * Vendor background-policy diagnosis for the relay/WebSocket keep-alive.
 *
 * HyperOS (MIUI PowerKeeper) keeps its own "no restriction" app list in
 * Settings.System `MILLET_NO_RESTRICT_APP`. Apps not in that list can be frozen by
 * GreezeManager after the screen turns off, even while a specialUse foreground
 * service is running. A frozen process cannot service the local V4 WebSocket:
 * the peer eventually resets the connection and DG-LAB APP reports a failed /
 * dropped connection. The standard deviceidle whitelist alone was verified not
 * to change the HyperOS policy; the user-facing fix is the per-app
 * "省电策略 → 无限制" setting (which adds the package to this list).
 *
 * This pure model only parses the observed value; platform reads live in the UI
 * layer. Non-Xiaomi devices are NOT_APPLICABLE so no OEM-specific warning is shown.
 */
enum class BackgroundPolicyStatus { UNRESTRICTED, RESTRICTED, UNKNOWN, NOT_APPLICABLE }

object BackgroundPolicyModel {
    const val MIUI_NO_RESTRICT_APP_KEY = "MILLET_NO_RESTRICT_APP"

    fun isXiaomiManufacturer(manufacturer: String?): Boolean {
        val value = manufacturer?.trim()?.lowercase() ?: return false
        return value.contains("xiaomi") || value.contains("redmi") || value.contains("poco")
    }

    fun parsePackageList(raw: String?): Set<String> =
        raw?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()

    fun evaluate(manufacturer: String?, rawNoRestrictList: String?, packageName: String): BackgroundPolicyStatus {
        if (!isXiaomiManufacturer(manufacturer)) return BackgroundPolicyStatus.NOT_APPLICABLE
        if (rawNoRestrictList.isNullOrBlank()) return BackgroundPolicyStatus.UNKNOWN
        return if (parsePackageList(rawNoRestrictList).contains(packageName)) {
            BackgroundPolicyStatus.UNRESTRICTED
        } else {
            BackgroundPolicyStatus.RESTRICTED
        }
    }
}
