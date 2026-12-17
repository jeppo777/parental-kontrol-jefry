package com.example.parentalcontrol

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.parentalcontrol.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.pinInput.setText(Prefs.getPin(this))
        binding.blockedPackagesInput.setText(Prefs.getBlockedPackagesRaw(this))
        binding.deviceIdInput.setText(Prefs.getDeviceId(this))
        binding.remoteEnabledCheck.isChecked = Prefs.isRemoteEnabled(this)
        binding.webFilterEnabledCheck.isChecked = Prefs.isWebFilterEnabled(this)
        binding.blockedDomainsInput.setText(Prefs.getBlockedDomainsRaw(this))
        binding.locationEnabledCheck.isChecked = Prefs.isLocationEnabled(this)

        binding.btnSavePin.setOnClickListener { savePin() }
        binding.btnSaveRules.setOnClickListener { saveRules() }
        binding.btnSaveRemote.setOnClickListener { saveRemoteSettings() }
        binding.btnSyncNow.setOnClickListener { syncNow() }

        binding.btnUsageAccess.setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }
        binding.btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        binding.btnOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
        binding.btnBattery.setOnClickListener { requestIgnoreBatteryOptimizations() }
        binding.btnHuaweiSettings.setOnClickListener { openAppSettings() }

        binding.btnSaveWebFilter.setOnClickListener { saveWebFilterSettings() }
        binding.btnEnableVpn.setOnClickListener { prepareAndStartVpn() }
        binding.btnSaveLocation.setOnClickListener { saveLocationSettings() }
        binding.btnLocationSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }

        binding.btnStart.setOnClickListener { startMonitorService() }
        binding.btnStop.setOnClickListener { confirmStopWithPin() }

        requestNotificationPermissionIfNeeded()
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun savePin() {
        val pin = binding.pinInput.text.toString().trim()
        if (pin.length < 4) {
            Toast.makeText(this, "PIN minimal 4 digit", Toast.LENGTH_SHORT).show()
            return
        }
        Prefs.setPin(this, pin)
        Toast.makeText(this, "PIN disimpan", Toast.LENGTH_SHORT).show()
    }

    private fun saveRules() {
        val raw = binding.blockedPackagesInput.text.toString()
        val packages = raw.split(',', '\n', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        Prefs.setBlockedPackages(this, packages)
        Toast.makeText(this, "Aturan lokal disimpan (${packages.size} paket)", Toast.LENGTH_SHORT).show()
        refreshStatus()
    }

    private fun saveRemoteSettings() {
        val deviceId = binding.deviceIdInput.text.toString().trim()
        if (deviceId.isNotEmpty() && !Regex("^[a-zA-Z0-9._-]{3,64}$").matches(deviceId)) {
            Toast.makeText(this, "Device ID tidak valid (3-64, huruf/angka/.-_)", Toast.LENGTH_SHORT).show()
            return
        }
        Prefs.setDeviceId(this, deviceId)
        Prefs.setRemoteEnabled(this, binding.remoteEnabledCheck.isChecked)
        Toast.makeText(this, "Pengaturan remote disimpan", Toast.LENGTH_SHORT).show()

        val sync = RemoteSyncManager(this)
        if (Prefs.isRemoteEnabled(this) && sync.isConfigured()) {
            sync.startRulesListener()
            sync.syncRulesAsync()
            sync.pushStatusAsync("settings_saved")
        } else {
            sync.stopRulesListener()
        }
        refreshStatus()
    }

    private fun syncNow() {
        val sync = RemoteSyncManager(this)
        Prefs.setDeviceId(this, binding.deviceIdInput.text.toString().trim())
        Prefs.setRemoteEnabled(this, binding.remoteEnabledCheck.isChecked)
        if (!Prefs.isRemoteEnabled(this)) {
            Toast.makeText(this, "Remote dinonaktifkan", Toast.LENGTH_SHORT).show()
            return
        }
        if (!sync.isConfigured()) {
            Toast.makeText(this, "Isi Device ID dan firebase_config.xml dulu", Toast.LENGTH_LONG).show()
            return
        }
        sync.startRulesListener()
        sync.syncRulesAsync()
        sync.pushStatusAsync("manual_sync")
        Toast.makeText(this, "Sinkronisasi diminta...", Toast.LENGTH_SHORT).show()
        refreshStatus()
    }

    private fun saveWebFilterSettings() {
        val enabled = binding.webFilterEnabledCheck.isChecked
        val domains = binding.blockedDomainsInput.text.toString()
            .split(',', '\n', ';', ' ')
            .map { Prefs.normalizeDomain(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        Prefs.setWebFilterEnabled(this, enabled)
        Prefs.setBlockedDomains(this, domains)
        Toast.makeText(this, "Web filter disimpan (${domains.size} domain)", Toast.LENGTH_SHORT).show()

        val sync = RemoteSyncManager(this)
        sync.applyWebFilterState()
        if (Prefs.isRemoteEnabled(this) && sync.isConfigured()) {
            sync.pushStatusAsync("web_filter_saved")
        }
        refreshStatus()
    }

    private fun prepareAndStartVpn() {
        if (!binding.webFilterEnabledCheck.isChecked) {
            binding.webFilterEnabledCheck.isChecked = true
        }
        saveWebFilterSettings()
        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            startActivityForResult(prepareIntent, REQ_VPN)
        } else {
            startWebFilterVpn()
        }
    }

    private fun startWebFilterVpn() {
        val intent = Intent(this, WebFilterVpnService::class.java)
        try {
            startService(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal memulai VPN filter: ${e.message}", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "VPN web filter diminta aktif", Toast.LENGTH_SHORT).show()
        refreshStatus()
    }

    private fun saveLocationSettings() {
        val enabled = binding.locationEnabledCheck.isChecked
        Prefs.setLocationEnabled(this, enabled)
        if (enabled) {
            requestLocationPermissionsIfNeeded()
        }
        val sync = RemoteSyncManager(this)
        if (Prefs.isRemoteEnabled(this) && sync.isConfigured()) {
            sync.pushStatusAsync("location_setting_saved")
        }
        Toast.makeText(this, "Pengaturan lokasi disimpan", Toast.LENGTH_SHORT).show()
        refreshStatus()
    }

    private fun requestLocationPermissionsIfNeeded() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), REQ_LOCATION)
            return
        }
        // Background location (Android 10+) perlu izin terpisah lewat settings di banyak perangkat
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bg = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            if (bg != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Untuk pelacakan lebih stabil, izinkan lokasi 'Sepanjang waktu' di pengaturan.", Toast.LENGTH_LONG).show()
                try {
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                } catch (_: Exception) {}
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) {
                startWebFilterVpn()
            } else {
                Toast.makeText(this, "Izin VPN ditolak", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    100
                )
            }
        }
    }

    private fun startMonitorService() {
        Prefs.setServiceEnabled(this, true)
        val intent = Intent(this, MonitorService::class.java)
        ContextCompat.startForegroundService(this, intent)

        // Mulai remote sync/listener jika dikonfigurasi
        val sync = RemoteSyncManager(this)
        if (Prefs.isRemoteEnabled(this) && sync.isConfigured()) {
            sync.startRulesListener()
            sync.syncRulesAsync()
            sync.pushStatusAsync("service_started")
        }

        Toast.makeText(this, "Layanan dimulai", Toast.LENGTH_SHORT).show()
        refreshStatus()
    }

    private fun confirmStopWithPin() {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Masukkan PIN"
        }
        AlertDialog.Builder(this)
            .setTitle("Hentikan Layanan")
            .setMessage("Masukkan PIN orang tua untuk menghentikan layanan.")
            .setView(input)
            .setPositiveButton("Hentikan") { _, _ ->
                val pin = input.text.toString().trim()
                if (pin == Prefs.getPin(this)) {
                    Prefs.setServiceEnabled(this, false)
                    stopService(Intent(this, MonitorService::class.java))
                    Toast.makeText(this, "Layanan dihentikan", Toast.LENGTH_SHORT).show()
                    refreshStatus()
                } else {
                    Toast.makeText(this, "PIN salah", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun requestIgnoreBatteryOptimizations() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val ignoring = pm.isIgnoringBatteryOptimizations(packageName)
        if (ignoring) {
            Toast.makeText(this, "Optimasi baterai sudah dinonaktifkan", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            // Fallback ke layar pengaturan baterai umum
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun openAppSettings() {
        // Coba buka halaman detail aplikasi (tempat user bisa set App launch/battery di Huawei)
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun refreshStatus() {
        val usage = ServiceUtils.hasUsageStatsPermission(this)
        val accessibility = ServiceUtils.isAccessibilityEnabled(this)
        val overlay = ServiceUtils.isOverlayAllowed(this)
        val enabled = Prefs.isServiceEnabled(this)
        val blockedCount = Prefs.getBlockedPackages(this).size
        val remoteEnabled = Prefs.isRemoteEnabled(this)
        val deviceId = Prefs.getDeviceId(this).ifBlank { "(belum diisi)" }
        val sync = RemoteSyncManager(this)
        val remoteConfigured = sync.isConfigured()
        val lastSync = Prefs.getLastSyncAt(this)
        val lastSyncText = if (lastSync > 0) android.text.format.DateFormat.format("yyyy-MM-dd HH:mm:ss", lastSync).toString() else "-"
        val webFilterEnabled = Prefs.isWebFilterEnabled(this)
        val domainCount = Prefs.getBlockedDomains(this).size
        val locationEnabled = Prefs.isLocationEnabled(this)
        val locationPerm = LocationHelper.hasLocationPermission(this)
        val lastLoc = Prefs.getLastLocation(this)
        val lastLocText = if (lastLoc != null) {
            val at = (lastLoc["at"] as? Long) ?: 0L
            val atText = if (at > 0) android.text.format.DateFormat.format("HH:mm:ss", at).toString() else "-"
            "OK ($atText)"
        } else "-"

        val status = buildString {
            append("Layanan diaktifkan: ").append(if (enabled) "YA" else "TIDAK").append('\n')
            append("Usage Access: ").append(if (usage) "OK" else "BELUM").append('\n')
            append("Accessibility: ").append(if (accessibility) "OK" else "BELUM").append('\n')
            append("Overlay: ").append(if (overlay) "OK" else "BELUM").append('\n')
            append("Paket diblokir: ").append(blockedCount).append('\n')
            append("Web filter: ").append(if (webFilterEnabled) "AKTIF" else "NONAKTIF")
            append(" | Domain diblokir: ").append(domainCount).append('\n')
            append("Lokasi: ").append(if (locationEnabled) "AKTIF" else "NONAKTIF")
            append(" | Izin lokasi: ").append(if (locationPerm) "OK" else "BELUM")
            append(" | Lokasi terakhir: ").append(lastLocText).append('\n')
            append("Remote: ").append(if (remoteEnabled) "AKTIF" else "NONAKTIF")
            append(" | Config: ").append(if (remoteConfigured) "OK" else "BELUM").append('\n')
            append("Device ID: ").append(deviceId).append('\n')
            append("Sinkron terakhir: ").append(lastSyncText).append('\n')
            append("Catatan: di Huawei, set App launch manual & izinkan background + lokasi.")
        }
        binding.statusText.text = status
    }

    companion object {
        private const val REQ_VPN = 2001
        private const val REQ_LOCATION = 2002
    }
}
