package com.example.parentalcontrol

import android.util.Log
import com.huawei.hms.push.HmsMessageService
import com.huawei.hms.push.RemoteMessage

/**
 * Menerima push HMS (real-time) untuk memicu refresh aturan dari Firebase.
 * Ini berguna khususnya pada perangkat Huawei (HMS). Sinkronisasi utama tetap melalui Firebase.
 */
class HmsPushService : HmsMessageService() {

    override fun onNewToken(token: String?) {
        super.onNewToken(token)
        Log.i(TAG, "HMS push token received")
        if (!token.isNullOrBlank()) {
            Prefs.setHmsPushToken(applicationContext, token)
            RemoteSyncManager(applicationContext).pushStatusAsync("hms_token_updated")
        }
    }

    override fun onMessageReceived(message: RemoteMessage?) {
        super.onMessageReceived(message)
        Log.i(TAG, "HMS push message received")
        // Pesan bisa berupa "refresh_rules" / "sync". Untuk MVP kita cukup trigger sync.
        RemoteSyncManager(applicationContext).syncRulesAsync()
        RemoteSyncManager(applicationContext).pushStatusAsync("push_received")
    }

    companion object {
        private const val TAG = "HmsPushService"
    }
}
