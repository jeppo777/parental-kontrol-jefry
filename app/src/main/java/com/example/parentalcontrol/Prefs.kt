package com.example.parentalcontrol

import android.content.Context

object Prefs {
    private const val NAME = "parental_prefs"
    private const val KEY_BLOCKED_PACKAGES = "blocked_packages"
    private const val KEY_PIN = "pin"
    private const val KEY_SERVICE_ENABLED = "service_enabled"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_REMOTE_ENABLED = "remote_enabled"
    private const val KEY_HMS_PUSH_TOKEN = "hms_push_token"
    private const val KEY_LAST_SYNC_AT = "last_sync_at"

    // Web filter (DNS/VPN based)
    private const val KEY_WEB_FILTER_ENABLED = "web_filter_enabled"
    private const val KEY_BLOCKED_DOMAINS = "blocked_domains"

    // Location monitoring
    private const val KEY_LOCATION_ENABLED = "location_enabled"
    private const val KEY_LAST_LAT = "last_lat"
    private const val KEY_LAST_LNG = "last_lng"
    private const val KEY_LAST_LOCATION_AT = "last_location_at"
    private const val KEY_LAST_LOCATION_ACC = "last_location_acc"

    private fun prefs(context: Context) =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun getBlockedPackages(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_BLOCKED_PACKAGES, "") ?: ""
        return raw.split(',', '\n', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun setBlockedPackages(context: Context, packages: Set<String>) {
        prefs(context).edit()
            .putString(KEY_BLOCKED_PACKAGES, packages.joinToString("\n"))
            .apply()
    }

    fun getBlockedPackagesRaw(context: Context): String {
        return prefs(context).getString(KEY_BLOCKED_PACKAGES, "") ?: ""
    }

    fun getPin(context: Context): String {
        return prefs(context).getString(KEY_PIN, "1234") ?: "1234"
    }

    fun setPin(context: Context, pin: String) {
        prefs(context).edit().putString(KEY_PIN, pin).apply()
    }

    fun isServiceEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_SERVICE_ENABLED, true)
    }

    fun setServiceEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SERVICE_ENABLED, enabled).apply()
    }

    fun getDeviceId(context: Context): String {
        return prefs(context).getString(KEY_DEVICE_ID, "") ?: ""
    }

    fun setDeviceId(context: Context, deviceId: String) {
        prefs(context).edit().putString(KEY_DEVICE_ID, deviceId.trim()).apply()
    }

    fun isRemoteEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_REMOTE_ENABLED, true)
    }

    fun setRemoteEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_REMOTE_ENABLED, enabled).apply()
    }

    fun getHmsPushToken(context: Context): String {
        return prefs(context).getString(KEY_HMS_PUSH_TOKEN, "") ?: ""
    }

    fun setHmsPushToken(context: Context, token: String) {
        prefs(context).edit().putString(KEY_HMS_PUSH_TOKEN, token).apply()
    }

    fun setLastSyncAt(context: Context, ts: Long) {
        prefs(context).edit().putLong(KEY_LAST_SYNC_AT, ts).apply()
    }

    fun getLastSyncAt(context: Context): Long {
        return prefs(context).getLong(KEY_LAST_SYNC_AT, 0L)
    }

    // ---- Web filter ----
    fun isWebFilterEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_WEB_FILTER_ENABLED, false)
    }

    fun setWebFilterEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_WEB_FILTER_ENABLED, enabled).apply()
    }

    fun getBlockedDomains(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_BLOCKED_DOMAINS, "") ?: ""
        return raw.split(',', '\n', ';', ' ')
            .map { normalizeDomain(it) }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun setBlockedDomains(context: Context, domains: Set<String>) {
        val cleaned = domains.map { normalizeDomain(it) }.filter { it.isNotEmpty() }.toSet()
        prefs(context).edit().putString(KEY_BLOCKED_DOMAINS, cleaned.joinToString("\n")).apply()
    }

    fun getBlockedDomainsRaw(context: Context): String {
        return prefs(context).getString(KEY_BLOCKED_DOMAINS, "") ?: ""
    }

    fun normalizeDomain(input: String): String {
        var d = input.trim().lowercase()
        if (d.isEmpty()) return ""
        // Strip scheme/path if user pasted URL
        d = d.removePrefix("https://").removePrefix("http://")
        d = d.substringBefore('/').substringBefore('?').substringBefore('#')
        d = d.removePrefix("www.")
        d = d.trim('.')
        return d
    }

    // ---- Location ----
    fun isLocationEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_LOCATION_ENABLED, false)
    }

    fun setLocationEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LOCATION_ENABLED, enabled).apply()
    }

    fun setLastLocation(context: Context, lat: Double, lng: Double, accuracy: Float, at: Long) {
        prefs(context).edit()
            .putString(KEY_LAST_LAT, lat.toString())
            .putString(KEY_LAST_LNG, lng.toString())
            .putFloat(KEY_LAST_LOCATION_ACC, accuracy)
            .putLong(KEY_LAST_LOCATION_AT, at)
            .apply()
    }

    fun getLastLocation(context: Context): Map<String, Any>? {
        val lat = prefs(context).getString(KEY_LAST_LAT, null)?.toDoubleOrNull() ?: return null
        val lng = prefs(context).getString(KEY_LAST_LNG, null)?.toDoubleOrNull() ?: return null
        val at = prefs(context).getLong(KEY_LAST_LOCATION_AT, 0L)
        val acc = prefs(context).getFloat(KEY_LAST_LOCATION_ACC, -1f)
        return mapOf("lat" to lat, "lng" to lng, "accuracy" to acc, "at" to at)
    }
}
