package com.example.parentalcontrol

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

class AppBlockerAccessibilityService : AccessibilityService() {

    private var lastBlockedPackage: String? = null
    private var lastBlockAt: Long = 0L
    private var remoteSync: RemoteSyncManager? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        remoteSync = RemoteSyncManager(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!Prefs.isServiceEnabled(this)) return
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) return

        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        if (pkg == "com.android.systemui") return

        val blocked = Prefs.getBlockedPackages(this)
        if (!blocked.contains(pkg)) return

        val now = System.currentTimeMillis()
        if (pkg == lastBlockedPackage && now - lastBlockAt < 1500) return
        lastBlockedPackage = pkg
        lastBlockAt = now

        // Laporkan ke Firebase (best effort)
        try {
            if (Prefs.isRemoteEnabled(this)) {
                remoteSync?.reportBlockedApp(pkg)
            }
        } catch (_: Exception) {}

        val intent = Intent(this, BlockActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(BlockActivity.EXTRA_BLOCKED_PACKAGE, pkg)
        }
        startActivity(intent)
    }

    override fun onInterrupt() {
        // No-op
    }
}
