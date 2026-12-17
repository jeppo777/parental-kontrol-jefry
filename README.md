# Parental Control (MVP + Remote Sync) untuk Huawei MatePad

Proyek Android (Kotlin) ini bisa dipasang sebagai **APK** di Huawei MatePad (Android/EMUI atau HarmonyOS yang masih mendukung APK Android).  
Mendukung kontrol **lokal di perangkat** dan **kontrol jarak jauh** via **Firebase Realtime Database** (dashboard web). Mendukung perangkat target **HMS + GMS**.

> Catatan: gunakan untuk perangkat anak sendiri dengan izin wali/orang tua dan sesuai hukum setempat. Transparansi ke anak dianjurkan.

## Apa yang sudah ada
### Di APK MatePad (anak)
- Foreground service (notifikasi persisten) untuk pemantauan.
- Blokir aplikasi berdasarkan package name.
- Deteksi app terblokir via `AccessibilityService` + `UsageStatsManager`.
- Layar blokir saat aplikasi terlarang dibuka.
- PIN orang tua untuk menghentikan layanan.
- Auto-start setelah boot/update paket (best effort, tergantung kebijakan Huawei).
- **Web filter (DNS/VPN, MVP)**: blokir domain tertentu (mis. youtube.com, tiktok.com) melalui VPN lokal berbasis DNS.
- **Lokasi jarak jauh**: kirim lokasi terakhir perangkat ke Firebase secara berkala (butuh izin lokasi).
- **Remote sync Firebase**:
  - baca aturan blokir app/domain/lokasi dari `devices/{deviceId}/rules`
  - kirim status/heartbeat ke `devices/{deviceId}/status`
  - kirim log app diblokir & lokasi terakhir ke `devices/{deviceId}/logs`
- **HMS Push Kit receiver** (`HmsPushService`) untuk trigger refresh aturan saat push masuk (real-time).

### Di Dashboard Orang Tua (`dashboard-web/`)
- Login/daftar (Firebase Auth Email/Password).
- Pilih Device ID.
- Set daftar package yang diblokir + aktif/nonaktif layanan.
- Set **web filter domain** (aktif/nonaktif + daftar domain).
- Set **pelaporan lokasi** (aktif/nonaktif) dan lihat lokasi terakhir + link Google Maps.
- Lihat status perangkat & log blokir terakhir.
- Bisa dibuka dari browser desktop atau **HP Android orang tua**.

## Kontrol dari mana?
- **Lokal:** langsung di aplikasi MatePad (PIN + aturan lokal).
- **Jarak jauh:** dari `dashboard-web` (web/HP Android orang tua) yang menulis aturan ke Firebase. MatePad akan sinkron otomatis (listener + polling fallback) dan/atau saat menerima HMS Push.

## Struktur Firebase (Realtime Database)
- `devices/{deviceId}/rules/blockedPackages` : array string package name
- `devices/{deviceId}/rules/serviceEnabled` : boolean
- `devices/{deviceId}/rules/webFilterEnabled` : boolean
- `devices/{deviceId}/rules/blockedDomains` : array domain (contoh: `youtube.com`)
- `devices/{deviceId}/rules/locationEnabled` : boolean
- `devices/{deviceId}/rules/updatedAt` : timestamp
- `devices/{deviceId}/commands/refreshRules` : timestamp (trigger)
- `devices/{deviceId}/status/lastSeen` : timestamp
- `devices/{deviceId}/status/serviceEnabled` : boolean
- `devices/{deviceId}/status/webFilterEnabled` : boolean
- `devices/{deviceId}/status/locationEnabled` : boolean
- `devices/{deviceId}/status/deviceName` : string
- `devices/{deviceId}/status/hmsPushToken` : string (jika HMS token tersedia)
- `devices/{deviceId}/status/lastLocation` : { lat, lng, accuracy, at }
- `devices/{deviceId}/logs/lastBlocked` : { packageName, at, type }
- `devices/{deviceId}/logs/lastLocation` : { lat, lng, accuracy, at }

## Setup yang perlu Anda isi (wajib untuk remote control)
### 1) Firebase project
1. Buat project di Firebase Console.
2. Aktifkan **Authentication (Email/Password)**.
3. Aktifkan **Realtime Database**.
4. Buat Web App dan salin config ke `dashboard-web/firebase-config.js`.
5. (Untuk APK) tambahkan Android app dengan package `com.example.parentalcontrol` lalu unduh `google-services.json` dan taruh di `app/google-services.json` (disarankan).  
   Alternatif cepat: isi `app/src/main/res/values/firebase_config.xml`.

### 2) HMS Push Kit (real-time command)
Untuk push real-time yang benar-benar dikirim dari server ke perangkat:
1. Daftar di AppGallery Connect, aktifkan Push Kit, dapatkan `agconnect-services.json` lalu taruh di `app/agconnect-services.json`.
2. Uncomment plugin AGConnect di:
   - `build.gradle.kts` (root)
   - `app/build.gradle.kts`
3. Siapkan backend kecil (Cloud Function/server) untuk mengirim HMS push ke token di `devices/{deviceId}/status/hmsPushToken` saat rules berubah.

> Tanpa backend push, remote control tetap bekerja lewat Firebase listener + polling fallback (cukup untuk MVP).

## Cara build APK
### Opsi A (paling mudah) - Android Studio
1. Buka folder `ParentalControl` di Android Studio.
2. Pastikan Android SDK terpasang dan Gradle sync sukses.
3. (Opsional remote) tambahkan `google-services.json` / isi `firebase_config.xml`.
4. Build: **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
5. APK debug: `app/build/outputs/apk/debug/app-debug.apk`

### Opsi B - CLI (jika SDK+Gradle sudah siap)
```bash
gradle assembleDebug
```

## Cara install & set di Huawei MatePad (penting agar tetap jalan)
1. Install `app-debug.apk` di MatePad.
2. Buka app:
   - set PIN
   - isi **Device ID** (harus sama dengan dashboard)
   - aktifkan remote sync (jika pakai Firebase)
   - isi aturan lokal (opsional)
3. Berikan izin:
   - Usage Access
   - Accessibility (App Blocker)
   - Tampil di atas aplikasi lain (Overlay)
   - Notifikasi
   - Lokasi (untuk fitur lokasi; pilih "Allow all the time" jika tersedia agar lebih stabil)
4. Aktifkan fitur sesuai kebutuhan:
   - **Web Filter**: simpan domain lalu tekan **Aktifkan VPN Filter** dan setujui permintaan VPN
   - **Lokasi**: aktifkan pelaporan lokasi
5. Matikan optimasi baterai untuk app ini.
6. Di pengaturan Huawei:
   - **App launch / Launch management**: *Manage manually* → aktifkan Auto-launch, Secondary launch, Run in background
   - Izinkan aktivitas latar belakang & akses lokasi sesuai kebutuhan
7. Tekan **Mulai Layanan**.

## Batasan penting
- Tanpa **Device Owner / MDM provisioning**, anak masih bisa mematikan izin atau uninstall aplikasi (bisa dideteksi sebagian, tapi tidak 100% anti-bypass).
- HMS Push real-time butuh konfigurasi AppGallery Connect + backend pengirim push.
- Gunakan hanya pada perangkat milik sendiri/anak dengan izin wali dan sesuai hukum setempat.

## Folder proyek
- `app/` - source APK Android (MatePad)
- `dashboard-web/` - dashboard orang tua (web statis Firebase)
