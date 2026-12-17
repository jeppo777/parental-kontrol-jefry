package com.example.parentalcontrol

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

class MonitorService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastBlockedPackage: String? = null
    private var lastBlockAt: Long = 0L
    private lateinit var remoteSync: RemoteSyncManager

    private val pollRunnable = object : Runnable {
        override fun run() {
            checkForegroundApp()
            handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    private val syncRunnable = object : Runnable {
        override fun run() {
            if (Prefs.isRemoteEnabled(this@MonitorService) && remoteSync.isConfigured()) {
                remoteSync.syncRulesAsync()
                remoteSync.pushStatusAsync("heartbeat")
            }
            handler.postDelayed(this, SYNC_INTERVAL_MS)
        }
    }

    private val locationRunnable = object : Runnable {
        override fun run() {
            captureAndSendLocation()
            handler.postDelayed(this, LOCATION_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        remoteSync = RemoteSyncManager(this)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
        handler.post(pollRunnable)

        // Remote sync (Firebase rules + status). HMS Push akan memicu sync saat ada perintah.
        if (Prefs.isRemoteEnabled(this) && remoteSync.isConfigured()) {
            remoteSync.startRulesListener()
            remoteSync.syncRulesAsync()
            remoteSync.pushStatusAsync("service_created")
        }
        handler.postDelayed(syncRunnable, SYNC_INTERVAL_MS)

        // Apply web filter state and start location reporting
        remoteSync.applyWebFilterState()
        handler.post(locationRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.isServiceEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollRunnable)
        handler.removeCallbacks(syncRunnable)
        handler.removeCallbacks(locationRunnable)
        if (::remoteSync.isInitialized) {
            remoteSync.stopRulesListener()
        }
        super.onDestroy()
        // Coba hidupkan lagi jika layanan masih diaktifkan (bergantung kebijakan sistem/Huawei)
        if (Prefs.isServiceEnabled(this)) {
            val restartIntent = Intent(applicationContext, MonitorService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    applicationContext.startForegroundService(restartIntent)
                } else {
                    applicationContext.startService(restartIntent)
                }
            } catch (_: Exception) {
                // Abaikan; BootReceiver/WorkManager (bila ditambah) bisa jadi fallback
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun checkForegroundApp() {
        if (!ServiceUtils.hasUsageStatsPermission(this)) return
        val topPackage = getTopPackageName() ?: return
        if (topPackage == packageName) return

        val blocked = Prefs.getBlockedPackages(this)
        if (blocked.contains(topPackage)) {
            showBlockScreen(topPackage)
        }
    }

    private fun getTopPackageName(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val begin = end - 10_000
        val events = usm.queryEvents(begin, end) ?: return null
        val event = UsageEvents.Event()
        var lastPackage: String? = null
        var lastTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            ) {
                if (event.timeStamp >= lastTime) {
                    lastTime = event.timeStamp
                    lastPackage = event.packageName
                }
            }
        }
        return lastPackage
    }

    private fun showBlockScreen(packageName: String) {
        val now = System.currentTimeMillis()
        if (packageName == lastBlockedPackage && now - lastBlockAt < 1500) return
        lastBlockedPackage = packageName
        lastBlockAt = now

        // Laporkan ke Firebase (untuk dashboard orang tua)
        if (Prefs.isRemoteEnabled(this) && ::remoteSync.isInitialized) {
            remoteSync.reportBlockedApp(packageName)
        }

        val intent = Intent(this, BlockActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(BlockActivity.EXTRA_BLOCKED_PACKAGE, packageName)
        }
        startActivity(intent)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.monitoring_active))
            .setContentText(getString(R.string.monitoring_desc))
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun captureAndSendLocation() {
        if (!Prefs.isServiceEnabled(this) || !Prefs.isLocationEnabled(this)) return
        if (!LocationHelper.hasLocationPermission(this)) return
        LocationHelper.fetchLocation(this) { location ->
            if (location == null) return@fetchLocation
            Prefs.setLastLocation(this, location.latitude, location.longitude, location.accuracy, System.currentTimeMillis())
            if (Prefs.isRemoteEnabled(this) && ::remoteSync.isInitialized) {
                remoteSync.pushLocationAsync(
                    location.latitude,
                    location.longitude,
                    location.accuracy,
                    System.currentTimeMillis()
                )
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "parental_monitor_channel"
        private const val NOTIFICATION_ID = 1001
        private const val POLL_INTERVAL_MS = 1500L
        private const val SYNC_INTERVAL_MS = 60_000L // polling fallback (selain HMS push / listener realtime)
        private const val LOCATION_INTERVAL_MS = 5 * 60_000L // update lokasi berkala
    }
}
