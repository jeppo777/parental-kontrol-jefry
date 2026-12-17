package com.example.parentalcontrol

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.database.ServerValue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sinkronisasi aturan & status dengan Firebase Realtime Database.
 *
 * Struktur data:
 * devices/{deviceId}/rules/blockedPackages: ["com.a", "com.b"]
 * devices/{deviceId}/rules/serviceEnabled: true
 * devices/{deviceId}/rules/updatedAt: <ts>
 * devices/{deviceId}/status/lastSeen: <ts>
 * devices/{deviceId}/status/serviceEnabled: true
 * devices/{deviceId}/status/deviceName: "HUAWEI MatePad"
 * devices/{deviceId}/status/appVersion: "1.0"
 * devices/{deviceId}/logs/lastBlocked: { packageName, at }
 */
class RemoteSyncManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("parental_prefs", Context.MODE_PRIVATE)

    fun isConfigured(): Boolean {
        val deviceId = Prefs.getDeviceId(appContext)
        val dbUrl = getDatabaseUrl()
        return deviceId.isNotBlank() && dbUrl.isNotBlank()
    }

    fun syncRulesAsync() {
        if (!Prefs.isRemoteEnabled(appContext)) return
        if (!isConfigured()) return
        Thread {
            try {
                val db = getDatabase() ?: return@Thread
                val deviceId = Prefs.getDeviceId(appContext)
                val rulesRef = db.getReference("devices").child(deviceId).child("rules")
                rulesRef.get().addOnSuccessListener { snapshot ->
                    applyRulesSnapshot(snapshot)
                    Prefs.setLastSyncAt(appContext, System.currentTimeMillis())
                    pushStatusAsync("rules_synced")
                }.addOnFailureListener { e ->
                    Log.w(TAG, "Failed to sync rules: ${e.message}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "syncRulesAsync error: ${e.message}")
            }
        }.start()
    }

    fun startRulesListener() {
        if (listenerStarted.get()) return
        if (!Prefs.isRemoteEnabled(appContext)) return
        if (!isConfigured()) return
        try {
            val db = getDatabase() ?: return
            val deviceId = Prefs.getDeviceId(appContext)
            val rulesRef = db.getReference("devices").child(deviceId).child("rules")
            rulesListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    applyRulesSnapshot(snapshot)
                    Prefs.setLastSyncAt(appContext, System.currentTimeMillis())
                }

                override fun onCancelled(error: DatabaseError) {
                    Log.w(TAG, "Rules listener cancelled: ${error.message}")
                }
            }
            rulesRef.addValueEventListener(rulesListener as ValueEventListener)
            listenerStarted.set(true)
            Log.i(TAG, "Rules listener started for device $deviceId")
        } catch (e: Exception) {
            Log.w(TAG, "startRulesListener error: ${e.message}")
        }
    }

    fun stopRulesListener() {
        try {
            val l = rulesListener ?: return
            val db = getDatabase() ?: return
            val deviceId = Prefs.getDeviceId(appContext)
            if (deviceId.isBlank()) return
            db.getReference("devices").child(deviceId).child("rules").removeEventListener(l)
        } catch (_: Exception) {
        } finally {
            rulesListener = null
            listenerStarted.set(false)
        }
    }

    fun pushStatusAsync(reason: String = "heartbeat") {
        if (!Prefs.isRemoteEnabled(appContext)) return
        if (!isConfigured()) return
        try {
            val db = getDatabase() ?: return
            val deviceId = Prefs.getDeviceId(appContext)
            val statusRef = db.getReference("devices").child(deviceId).child("status")
            val lastLoc = Prefs.getLastLocation(appContext)
            val status = mutableMapOf<String, Any>(
                "lastSeen" to ServerValue.TIMESTAMP,
                "serviceEnabled" to Prefs.isServiceEnabled(appContext),
                "webFilterEnabled" to Prefs.isWebFilterEnabled(appContext),
                "locationEnabled" to Prefs.isLocationEnabled(appContext),
                "deviceName" to (Build.MANUFACTURER + " " + Build.MODEL),
                "appVersion" to getAppVersion(),
                "reason" to reason,
                "hmsPushToken" to Prefs.getHmsPushToken(appContext)
            )
            if (lastLoc != null) {
                status["lastLocation"] = lastLoc
            }
            statusRef.updateChildren(status)
        } catch (e: Exception) {
            Log.w(TAG, "pushStatusAsync error: ${e.message}")
        }
    }

    fun reportBlockedApp(packageName: String) {
        if (!Prefs.isRemoteEnabled(appContext)) return
        if (!isConfigured()) return
        try {
            val db = getDatabase() ?: return
            val deviceId = Prefs.getDeviceId(appContext)
            val logsRef = db.getReference("devices").child(deviceId).child("logs")
            val event = mapOf(
                "packageName" to packageName,
                "at" to ServerValue.TIMESTAMP,
                "type" to "blocked"
            )
            logsRef.child("lastBlocked").setValue(event)
            logsRef.child("recent").push().setValue(event)
        } catch (e: Exception) {
            Log.w(TAG, "reportBlockedApp error: ${e.message}")
        }
    }

    fun pushLocationAsync(lat: Double, lng: Double, accuracy: Float, at: Long) {
        if (!Prefs.isRemoteEnabled(appContext)) return
        if (!isConfigured()) return
        try {
            val db = getDatabase() ?: return
            val deviceId = Prefs.getDeviceId(appContext)
            val root = db.getReference("devices").child(deviceId)
            val loc = mapOf(
                "lat" to lat,
                "lng" to lng,
                "accuracy" to accuracy,
                "at" to at
            )
            root.child("status").child("lastLocation").setValue(loc)
            root.child("logs").child("lastLocation").setValue(loc)
        } catch (e: Exception) {
            Log.w(TAG, "pushLocationAsync error: ${e.message}")
        }
    }

    private fun applyRulesSnapshot(snapshot: DataSnapshot) {
        if (!snapshot.exists()) return

        // serviceEnabled
        val serviceEnabled = snapshot.child("serviceEnabled").getValue(Boolean::class.java)
        if (serviceEnabled != null) {
            val current = Prefs.isServiceEnabled(appContext)
            if (current != serviceEnabled) {
                Prefs.setServiceEnabled(appContext, serviceEnabled)
                // Start/stop service to reflect remote command
                val intent = android.content.Intent(appContext, MonitorService::class.java)
                if (serviceEnabled) {
                    try {
                        androidx.core.content.ContextCompat.startForegroundService(appContext, intent)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to start service from remote rule: ${e.message}")
                    }
                } else {
                    appContext.stopService(intent)
                }
            }
        }

        // blockedPackages (array or raw string)
        val packages = mutableSetOf<String>()
        val blockedNode = snapshot.child("blockedPackages")
        if (blockedNode.exists()) {
            if (blockedNode.hasChildren()) {
                for (child in blockedNode.children) {
                    val v = child.getValue(String::class.java)?.trim()
                    if (!v.isNullOrEmpty()) packages.add(v)
                }
            } else {
                val raw = blockedNode.getValue(String::class.java) ?: ""
                packages.addAll(parsePackages(raw))
            }
        } else {
            val raw = snapshot.child("blockedPackagesRaw").getValue(String::class.java) ?: ""
            if (raw.isNotBlank()) packages.addAll(parsePackages(raw))
        }

        if (packages.isNotEmpty() || snapshot.hasChild("blockedPackages") || snapshot.hasChild("blockedPackagesRaw")) {
            Prefs.setBlockedPackages(appContext, packages)
            Log.i(TAG, "Applied remote rules: ${packages.size} packages")
        }

        // Web filter
        val webFilterEnabled = snapshot.child("webFilterEnabled").getValue(Boolean::class.java)
        if (webFilterEnabled != null) {
            Prefs.setWebFilterEnabled(appContext, webFilterEnabled)
        }
        val blockedDomains = mutableSetOf<String>()
        val domainsNode = snapshot.child("blockedDomains")
        if (domainsNode.exists()) {
            if (domainsNode.hasChildren()) {
                for (child in domainsNode.children) {
                    val v = child.getValue(String::class.java)?.trim()
                    if (!v.isNullOrEmpty()) blockedDomains.add(Prefs.normalizeDomain(v))
                }
            } else {
                val raw = domainsNode.getValue(String::class.java) ?: ""
                blockedDomains.addAll(parseDomains(raw))
            }
        } else {
            val raw = snapshot.child("blockedDomainsRaw").getValue(String::class.java) ?: ""
            if (raw.isNotBlank()) blockedDomains.addAll(parseDomains(raw))
        }
        if (snapshot.hasChild("blockedDomains") || snapshot.hasChild("blockedDomainsRaw")) {
            Prefs.setBlockedDomains(appContext, blockedDomains)
        }

        // Apply VPN service state based on rules
        applyWebFilterState()

        // Location
        val locationEnabled = snapshot.child("locationEnabled").getValue(Boolean::class.java)
        if (locationEnabled != null) {
            Prefs.setLocationEnabled(appContext, locationEnabled)
        }
    }

    private fun parseDomains(raw: String): Set<String> {
        return raw.split(',', '\n', ';', ' ')
            .map { Prefs.normalizeDomain(it) }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun applyWebFilterState() {
        val shouldRun = Prefs.isServiceEnabled(appContext) && Prefs.isWebFilterEnabled(appContext)
        val intent = android.content.Intent(appContext, WebFilterVpnService::class.java)
        if (shouldRun) {
            // Only start if VPN permission already granted; otherwise user must enable from app UI.
            val prepared = android.net.VpnService.prepare(appContext)
            if (prepared == null) {
                try {
                    appContext.startService(intent)
                } catch (_: Exception) {
                }
            }
        } else {
            try {
                appContext.stopService(android.content.Intent(appContext, WebFilterVpnService::class.java).setAction(WebFilterVpnService.ACTION_STOP))
                appContext.stopService(intent)
            } catch (_: Exception) {}
        }
    }

    private fun parsePackages(raw: String): Set<String> {
        return raw.split(',', '\n', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun getDatabase(): FirebaseDatabase? {
        val dbUrl = getDatabaseUrl()
        if (dbUrl.isBlank()) return null
        ensureFirebaseInitialized(dbUrl) ?: return null
        return try {
            FirebaseDatabase.getInstance(dbUrl)
        } catch (e: Exception) {
            Log.w(TAG, "getDatabase error: ${e.message}")
            null
        }
    }

    private fun ensureFirebaseInitialized(dbUrl: String): FirebaseApp? {
        return try {
            if (FirebaseApp.getApps(appContext).isNotEmpty()) {
                FirebaseApp.getInstance()
            } else {
                // Manual init fallback (berguna jika google-services.json belum disertakan).
                // Isi nilai-nilai ini lewat strings.xml / firebase_config.xml.
                val apiKey = getStringRes("firebase_api_key")
                val appId = getStringRes("firebase_app_id")
                val projectId = getStringRes("firebase_project_id")
                if (apiKey.isBlank() || appId.isBlank() || projectId.isBlank()) {
                    Log.w(TAG, "Firebase config missing. Add google-services.json or fill firebase_config.xml")
                    return null
                }
                val options = FirebaseOptions.Builder()
                    .setApiKey(apiKey)
                    .setApplicationId(appId)
                    .setProjectId(projectId)
                    .setDatabaseUrl(dbUrl)
                    .build()
                FirebaseApp.initializeApp(appContext, options)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Firebase init error: ${e.message}")
            null
        }
    }

    private fun getDatabaseUrl(): String {
        // Prioritas: resource config (mudah diedit saat build)
        val fromRes = getStringRes("firebase_database_url")
        return fromRes.trim()
    }

    private fun getStringRes(name: String): String {
        val id = appContext.resources.getIdentifier(name, "string", appContext.packageName)
        return if (id != 0) appContext.getString(id).trim() else ""
    }

    private fun getAppVersion(): String {
        return try {
            val p = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
            p.versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }
    }

    companion object {
        private const val TAG = "RemoteSyncManager"
        private val listenerStarted = AtomicBoolean(false)
        private var rulesListener: ValueEventListener? = null
    }
}
