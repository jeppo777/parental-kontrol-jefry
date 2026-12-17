# Dashboard Web Orang Tua (Firebase)

Dashboard ini adalah halaman web statis untuk mengontrol aturan parental control di MatePad dari jarak jauh (via Firebase Realtime Database). Bisa dibuka dari browser desktop atau **browser HP Android orang tua**.

## File penting
- `index.html` — UI dashboard
- `app.js` — logika login + baca/tulis aturan ke Firebase
- `styles.css` — tampilan
- `firebase-config.js` — **isi konfigurasi Firebase project Anda** (wajib)
- `firebase-config.example.js` — contoh format config

## Setup Firebase (cepat)
1. Buat project di [Firebase Console](https://console.firebase.google.com/).
2. Tambahkan **Web App** di project tersebut, lalu salin config ke `firebase-config.js`.
3. Aktifkan **Authentication > Sign-in method > Email/Password**.
4. Aktifkan **Realtime Database** (bukan Firestore).
5. Atur rules Realtime Database (contoh sederhana untuk akun orang tua yang login):

```json
{
  "rules": {
    "devices": {
      "$deviceId": {
        ".read": "auth != null",
        ".write": "auth != null"
      }
    }
  }
}
```

> Untuk produksi, batasi akses berdasarkan UID pemilik perangkat (mapping device ke owner).

## Cara pakai
1. Buka `index.html` (double click) atau host sebagai static site.
2. Login/daftar akun orang tua.
3. Masukkan **Device ID** yang sama dengan yang diisi di aplikasi MatePad (contoh: `matepad-anak-01`).
4. Isi daftar package yang diblokir, lalu klik **Simpan & Kirim Aturan**.

## Struktur data yang dipakai
- `devices/{deviceId}/rules/blockedPackages` (array string)
- `devices/{deviceId}/rules/serviceEnabled` (boolean)
- `devices/{deviceId}/rules/updatedAt` (timestamp)
- `devices/{deviceId}/status/*` (status dari perangkat MatePad)
- `devices/{deviceId}/logs/*` (log blokir dari perangkat MatePad)

## Catatan HMS Push (real-time)
Dashboard ini menulis aturan ke Firebase. Agar perangkat Huawei menerima perintah **real-time via HMS Push Kit**, Anda perlu backend kecil (Cloud Function/server) yang:
- membaca `commands/refreshRules` atau perubahan `rules`
- mengirim push HMS ke token perangkat (`status/hmsPushToken`)

Tanpa backend push, aplikasi MatePad tetap bisa sinkron lewat **Firebase listener + polling fallback** (saat online).
