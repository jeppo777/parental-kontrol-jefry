(() => {
  'use strict';

  // -------------------------
  // Helpers
  // -------------------------
  const $ = (id) => document.getElementById(id);
  const state = {
    user: null,
    deviceId: null,
    deviceRef: null,
    deviceListener: null,
    config: null,
  };

  function setMessage(el, text, type) {
    el.textContent = text || '';
    el.className = 'message' + (type ? ' ' + type : '');
  }

  function setPill(el, text, kind) {
    el.textContent = text;
    el.className = 'pill ' + (kind || 'pill-muted');
  }

  function parsePackages(raw) {
    return Array.from(new Set(
      String(raw || '')
        .split(/[\n,;\s]+/)
        .map(s => s.trim())
        .filter(Boolean)
    ));
  }

  function normalizeDomain(input) {
    let d = String(input || '').trim().toLowerCase();
    if (!d) return '';
    d = d.replace(/^https?:\/\//, '');
    d = d.split('/')[0].split('?')[0].split('#')[0];
    d = d.replace(/^\.+|\.+$/g, '');
    if (d.startsWith('www.')) d = d.slice(4);
    return d;
  }

  function parseDomains(raw) {
    return Array.from(new Set(
      String(raw || '')
        .split(/[\n,;\s]+/)
        .map(normalizeDomain)
        .filter(Boolean)
    ));
  }

  function formatTime(value) {
    if (!value) return '-';
    const d = new Date(value);
    if (Number.isNaN(d.getTime())) return String(value);
    return d.toLocaleString('id-ID');
  }

  function relativeTime(value) {
    if (!value) return '-';
    const t = typeof value === 'number' ? value : new Date(value).getTime();
    if (Number.isNaN(t)) return '-';
    const diff = Date.now() - t;
    if (diff < 0) return 'baru saja';
    const sec = Math.floor(diff / 1000);
    if (sec < 60) return sec + ' detik lalu';
    const min = Math.floor(sec / 60);
    if (min < 60) return min + ' menit lalu';
    const hr = Math.floor(min / 60);
    if (hr < 24) return hr + ' jam lalu';
    const day = Math.floor(hr / 24);
    return day + ' hari lalu';
  }

  function isConfigReady(cfg) {
    if (!cfg) return false;
    const required = ['apiKey', 'authDomain', 'databaseURL', 'projectId', 'appId'];
    return required.every(k => {
      const v = String(cfg[k] || '').trim();
      return v && !v.startsWith('PASTE_') && !v.includes('YOUR_PROJECT_ID') && !v.startsWith('YOUR_');
    });
  }

  function requireAuth() {
    if (!state.user) {
      setMessage($('rulesMessage'), 'Silakan login dulu.', 'error');
      return false;
    }
    return true;
  }

  function requireDevice() {
    if (!state.deviceId) {
      setMessage($('rulesMessage'), 'Masukkan Device ID lalu klik Hubungkan.', 'error');
      return false;
    }
    return true;
  }

  // -------------------------
  // Firebase init
  // -------------------------
  function initFirebase() {
    const cfg = window.FIREBASE_CONFIG;
    state.config = cfg;

    if (!window.firebase) {
      setMessage($('authMessage'), 'Firebase SDK gagal dimuat. Periksa koneksi internet.', 'error');
      return false;
    }
    if (!isConfigReady(cfg)) {
      setMessage($('authMessage'), 'firebase-config.js belum diisi. Salin dari firebase-config.example.js lalu isi konfigurasi Firebase project Anda.', 'error');
      setPill($('authStatus'), 'Config belum diisi', 'pill-bad');
      return false;
    }

    firebase.initializeApp(cfg);
    return true;
  }

  // -------------------------
  // Auth
  // -------------------------
  async function login() {
    const email = $('emailInput').value.trim();
    const password = $('passwordInput').value;
    if (!email || !password) {
      setMessage($('authMessage'), 'Email dan password wajib diisi.', 'error');
      return;
    }
    setMessage($('authMessage'), 'Memproses login...', '');
    try {
      await firebase.auth().signInWithEmailAndPassword(email, password);
      setMessage($('authMessage'), 'Login berhasil.', 'success');
    } catch (err) {
      setMessage($('authMessage'), humanAuthError(err), 'error');
    }
  }

  async function register() {
    const email = $('emailInput').value.trim();
    const password = $('passwordInput').value;
    if (!email || !password) {
      setMessage($('authMessage'), 'Email dan password wajib diisi.', 'error');
      return;
    }
    if (password.length < 6) {
      setMessage($('authMessage'), 'Password minimal 6 karakter.', 'error');
      return;
    }
    setMessage($('authMessage'), 'Membuat akun...', '');
    try {
      await firebase.auth().createUserWithEmailAndPassword(email, password);
      setMessage($('authMessage'), 'Akun dibuat dan login berhasil.', 'success');
    } catch (err) {
      setMessage($('authMessage'), humanAuthError(err), 'error');
    }
  }

  async function logout() {
    try {
      await firebase.auth().signOut();
      detachDeviceListener();
      setMessage($('authMessage'), 'Sudah logout.', 'success');
    } catch (err) {
      setMessage($('authMessage'), 'Gagal logout: ' + (err.message || err), 'error');
    }
  }

  function humanAuthError(err) {
    const code = err && err.code ? err.code : '';
    const map = {
      'auth/invalid-email': 'Format email tidak valid.',
      'auth/user-not-found': 'Akun tidak ditemukan.',
      'auth/wrong-password': 'Password salah.',
      'auth/invalid-credential': 'Email atau password salah.',
      'auth/email-already-in-use': 'Email sudah terdaftar.',
      'auth/weak-password': 'Password terlalu lemah (min 6 karakter).',
      'auth/operation-not-allowed': 'Email/Password belum diaktifkan di Firebase Auth.',
      'auth/unauthorized-domain': 'Domain ini belum diizinkan di Firebase Auth (Authorized domains).',
    };
    return map[code] || ('Gagal: ' + (err && err.message ? err.message : String(err)));
  }

  function onAuthChanged(user) {
    state.user = user;
    if (user) {
      setPill($('authStatus'), 'Login: ' + (user.email || user.uid), 'pill-ok');
      $('btnLogout').classList.remove('hidden');
      $('btnLogin').disabled = true;
      $('btnRegister').disabled = true;
      setMessage($('authMessage'), '', '');
    } else {
      setPill($('authStatus'), 'Belum login', 'pill-muted');
      $('btnLogout').classList.add('hidden');
      $('btnLogin').disabled = false;
      $('btnRegister').disabled = false;
    }
  }

  // -------------------------
  // Device binding / data
  // -------------------------
  function getDeviceIdInput() {
    return $('deviceIdInput').value.trim();
  }

  function attachDeviceListener(deviceId) {
    detachDeviceListener();
    state.deviceId = deviceId;
    state.deviceRef = firebase.database().ref('devices/' + deviceId);

    setMessage($('deviceMessage'), 'Menghubungkan ke perangkat...', '');
    $('deviceConnection').textContent = 'Menghubungkan...';

    state.deviceListener = state.deviceRef.on('value', (snapshot) => {
      const data = snapshot.val();
      if (!data) {
        $('deviceConnection').textContent = 'Belum ada data';
        $('lastSeen').textContent = '-';
        $('serviceState').textContent = '-';
        $('deviceName').textContent = '-';
        $('lastBlockedApp').textContent = '-';
        $('lastBlockedAt').textContent = '-';
        $('blockedCount').textContent = '0';
        $('appVersion').textContent = '-';
        $('eventLog').textContent = 'Belum ada data dari perangkat ini. Pastikan Device ID sama dengan di aplikasi MatePad.';
        setMessage($('deviceMessage'), 'Device ID belum memiliki data. Aturan tetap bisa disimpan dan akan dipakai saat perangkat terhubung.', '');
        return;
      }
      renderDeviceData(data);
      setMessage($('deviceMessage'), 'Terhubung ke perangkat: ' + deviceId, 'success');
    }, (err) => {
      setMessage($('deviceMessage'), 'Gagal membaca data: ' + (err.message || err) + '. Cek aturan Realtime Database.', 'error');
      $('deviceConnection').textContent = 'Gagal';
    });
  }

  function detachDeviceListener() {
    if (state.deviceRef && state.deviceListener) {
      state.deviceRef.off('value', state.deviceListener);
    }
    state.deviceRef = null;
    state.deviceListener = null;
  }

  function renderDeviceData(data) {
    const status = data.status || {};
    const rules = data.rules || {};
    const logs = data.logs || {};

    const lastSeen = status.lastSeen || data.lastSeen || null;
    const isOnline = lastSeen && (Date.now() - Number(lastSeen) < 2 * 60 * 1000);

    $('deviceConnection').textContent = isOnline ? 'Online (baru terlihat)' : 'Offline / belum check-in';
    $('lastSeen').textContent = lastSeen ? (formatTime(Number(lastSeen)) + ' (' + relativeTime(Number(lastSeen)) + ')') : '-';
    $('serviceState').textContent = (status.serviceEnabled === false || rules.serviceEnabled === false) ? 'Nonaktif' : 'Aktif';
    $('deviceName').textContent = status.deviceName || data.deviceName || '-';
    $('appVersion').textContent = status.appVersion || data.appVersion || '-';

    const blocked = Array.isArray(rules.blockedPackages)
      ? rules.blockedPackages
      : parsePackages(rules.blockedPackagesRaw || '');

    // Only fill textarea if user hasn't typed a different device's unsaved content in this session? 
    // We'll keep it simple: show what's in DB when data arrives.
    if (document.activeElement !== $('blockedPackagesInput')) {
      $('blockedPackagesInput').value = blocked.join('\n');
    }
    if (typeof rules.serviceEnabled === 'boolean') {
      $('serviceEnabledInput').checked = rules.serviceEnabled;
    }

    $('blockedCount').textContent = String(blocked.length);

    // Web filter rules
    const domains = Array.isArray(rules.blockedDomains)
      ? rules.blockedDomains.map(normalizeDomain).filter(Boolean)
      : parseDomains(rules.blockedDomainsRaw || '');
    if (document.activeElement !== $('blockedDomainsInput')) {
      $('blockedDomainsInput').value = domains.join('\n');
    }
    if (typeof rules.webFilterEnabled === 'boolean') {
      $('webFilterEnabledInput').checked = rules.webFilterEnabled;
    }

    // Location
    if (typeof rules.locationEnabled === 'boolean') {
      $('locationEnabledInput').checked = rules.locationEnabled;
    }
    renderLocation(status.lastLocation || logs.lastLocation || null);

    const lastBlocked = logs.lastBlocked || status.lastBlocked || null;
    if (lastBlocked && typeof lastBlocked === 'object') {
      $('lastBlockedApp').textContent = lastBlocked.packageName || lastBlocked.package || '-';
      $('lastBlockedAt').textContent = lastBlocked.at ? (formatTime(Number(lastBlocked.at)) + ' (' + relativeTime(Number(lastBlocked.at)) + ')') : '-';
    } else {
      $('lastBlockedApp').textContent = '-';
      $('lastBlockedAt').textContent = '-';
    }

    renderEventLog(logs);
  }

  function renderLocation(loc) {
    if (!loc || typeof loc !== 'object') {
      $('lastLocationText').textContent = '-';
      $('lastLocationAt').textContent = '-';
      $('lastLocationAccuracy').textContent = '-';
      $('lastLocationMap').textContent = '-';
      $('btnOpenMap').disabled = true;
      $('btnOpenMap').dataset.url = '';
      return;
    }
    const lat = Number(loc.lat);
    const lng = Number(loc.lng);
    const acc = loc.accuracy != null ? Number(loc.accuracy) : null;
    const at = loc.at ? Number(loc.at) : null;
    if (Number.isNaN(lat) || Number.isNaN(lng)) {
      $('lastLocationText').textContent = '-';
      $('lastLocationAt').textContent = '-';
      $('lastLocationAccuracy').textContent = '-';
      $('lastLocationMap').textContent = '-';
      $('btnOpenMap').disabled = true;
      $('btnOpenMap').dataset.url = '';
      return;
    }
    $('lastLocationText').textContent = lat.toFixed(6) + ', ' + lng.toFixed(6);
    $('lastLocationAt').textContent = at ? (formatTime(at) + ' (' + relativeTime(at) + ')') : '-';
    $('lastLocationAccuracy').textContent = (acc != null && !Number.isNaN(acc)) ? (acc.toFixed(1) + ' m') : '-';
    const url = 'https://www.google.com/maps?q=' + encodeURIComponent(lat + ',' + lng);
    $('lastLocationMap').textContent = url;
    $('btnOpenMap').disabled = false;
    $('btnOpenMap').dataset.url = url;
  }

  function renderEventLog(logs) {
    const lines = [];
    if (logs && logs.lastBlocked) {
      lines.push('[LAST BLOCKED]');
      lines.push(JSON.stringify(logs.lastBlocked, null, 2));
    }
    if (logs && logs.recent && typeof logs.recent === 'object') {
      lines.push('');
      lines.push('[RECENT EVENTS]');
      const entries = Object.entries(logs.recent)
        .map(([k, v]) => ({ key: k, ...(v || {}) }))
        .sort((a, b) => Number(b.at || 0) - Number(a.at || 0))
        .slice(0, 20);
      if (entries.length === 0) {
        lines.push('(kosong)');
      } else {
        for (const e of entries) {
          const t = e.at ? formatTime(Number(e.at)) : '-';
          lines.push(`- ${t} | ${e.type || 'event'} | ${e.packageName || e.message || ''}`);
        }
      }
    }
    if (lines.length === 0) {
      $('eventLog').textContent = 'Belum ada event.';
    } else {
      $('eventLog').textContent = lines.join('\n');
    }
  }

  // -------------------------
  // Save rules
  // -------------------------
  async function saveRules() {
    if (!requireAuth() || !requireDevice()) return;

    const packages = parsePackages($('blockedPackagesInput').value);
    const serviceEnabled = $('serviceEnabledInput').checked;
    const payload = {
      blockedPackages: packages,
      blockedPackagesRaw: packages.join('\n'),
      serviceEnabled: serviceEnabled,
      updatedAt: firebase.database.ServerValue.TIMESTAMP,
      updatedBy: state.user.email || state.user.uid,
    };

    setMessage($('rulesMessage'), 'Menyimpan aturan ke Firebase...', '');
    $('btnSaveRules').disabled = true;
    try {
      await firebase.database().ref('devices/' + state.deviceId + '/rules').update(payload);
      // also store a simple command timestamp to help polling clients detect change
      await firebase.database().ref('devices/' + state.deviceId + '/commands/refreshRules').set({
        at: firebase.database.ServerValue.TIMESTAMP,
        by: state.user.email || state.user.uid,
      });
      setMessage($('rulesMessage'), `Aturan tersimpan (${packages.length} paket). Perangkat akan menerima saat sinkron.`, 'success');
      $('blockedCount').textContent = String(packages.length);
    } catch (err) {
      setMessage($('rulesMessage'), 'Gagal menyimpan: ' + (err.message || err) + '. Cek login & rules Realtime Database.', 'error');
    } finally {
      $('btnSaveRules').disabled = false;
    }
  }

  async function saveWebFilterRules() {
    if (!requireAuth() || !requireDevice()) return;
    const domains = parseDomains($('blockedDomainsInput').value);
    const webFilterEnabled = $('webFilterEnabledInput').checked;
    const payload = {
      blockedDomains: domains,
      blockedDomainsRaw: domains.join('\n'),
      webFilterEnabled: webFilterEnabled,
      updatedAt: firebase.database.ServerValue.TIMESTAMP,
      updatedBy: state.user.email || state.user.uid,
    };
    setMessage($('webFilterMessage'), 'Menyimpan web filter...', '');
    $('btnSaveWebFilter').disabled = true;
    try {
      await firebase.database().ref('devices/' + state.deviceId + '/rules').update(payload);
      await firebase.database().ref('devices/' + state.deviceId + '/commands/refreshRules').set({
        at: firebase.database.ServerValue.TIMESTAMP,
        by: state.user.email || state.user.uid,
      });
      setMessage($('webFilterMessage'), `Web filter tersimpan (${domains.length} domain).`, 'success');
    } catch (err) {
      setMessage($('webFilterMessage'), 'Gagal menyimpan web filter: ' + (err.message || err), 'error');
    } finally {
      $('btnSaveWebFilter').disabled = false;
    }
  }

  async function saveLocationRule() {
    if (!requireAuth() || !requireDevice()) return;
    const locationEnabled = $('locationEnabledInput').checked;
    const payload = {
      locationEnabled: locationEnabled,
      updatedAt: firebase.database.ServerValue.TIMESTAMP,
      updatedBy: state.user.email || state.user.uid,
    };
    setMessage($('locationMessage'), 'Menyimpan pengaturan lokasi...', '');
    $('btnSaveLocationRule').disabled = true;
    try {
      await firebase.database().ref('devices/' + state.deviceId + '/rules').update(payload);
      await firebase.database().ref('devices/' + state.deviceId + '/commands/refreshRules').set({
        at: firebase.database.ServerValue.TIMESTAMP,
        by: state.user.email || state.user.uid,
      });
      setMessage($('locationMessage'), 'Pengaturan lokasi tersimpan. Pastikan izin lokasi di perangkat anak sudah diberikan.', 'success');
    } catch (err) {
      setMessage($('locationMessage'), 'Gagal menyimpan pengaturan lokasi: ' + (err.message || err), 'error');
    } finally {
      $('btnSaveLocationRule').disabled = false;
    }
  }

  function loadDevice() {
    const deviceId = getDeviceIdInput();
    if (!deviceId) {
      setMessage($('deviceMessage'), 'Device ID tidak boleh kosong.', 'error');
      return;
    }
    if (!/^[a-zA-Z0-9._-]{3,64}$/.test(deviceId)) {
      setMessage($('deviceMessage'), 'Device ID hanya boleh huruf/angka/titik/strip/underscore (3-64 karakter).', 'error');
      return;
    }
    localStorage.setItem('pc_dashboard_device_id', deviceId);
    attachDeviceListener(deviceId);
  }

  function refreshDevice() {
    if (!state.deviceId) {
      setMessage($('deviceMessage'), 'Belum ada perangkat yang dihubungkan.', 'error');
      return;
    }
    // Force a one-time read for feedback
    firebase.database().ref('devices/' + state.deviceId).get()
      .then(() => setMessage($('deviceMessage'), 'Data diperbarui.', 'success'))
      .catch((err) => setMessage($('deviceMessage'), 'Gagal refresh: ' + (err.message || err), 'error'));
  }

  // -------------------------
  // UI actions
  // -------------------------
  function addCommonBrowsers() {
    const common = [
      'com.android.chrome',
      'org.mozilla.firefox',
      'com.opera.browser',
      'com.microsoft.emmx',
      'com.brave.browser',
      'com.huawei.browser',
    ];
    const current = parsePackages($('blockedPackagesInput').value);
    const merged = Array.from(new Set([...current, ...common]));
    $('blockedPackagesInput').value = merged.join('\n');
    setMessage($('rulesMessage'), 'Contoh browser ditambahkan (belum disimpan).', '');
  }

  function clearRules() {
    $('blockedPackagesInput').value = '';
    $('serviceEnabledInput').checked = true;
    setMessage($('rulesMessage'), 'Daftar dikosongkan (belum disimpan).', '');
  }

  function addCommonDomains() {
    const common = [
      'youtube.com',
      'm.youtube.com',
      'tiktok.com',
      'facebook.com',
      'instagram.com',
      'x.com',
      'twitter.com'
    ];
    const current = parseDomains($('blockedDomainsInput').value);
    const merged = Array.from(new Set([...current, ...common]));
    $('blockedDomainsInput').value = merged.join('\n');
    setMessage($('webFilterMessage'), 'Contoh domain ditambahkan (belum disimpan).', '');
  }

  function openMap() {
    const url = $('btnOpenMap').dataset.url;
    if (url) window.open(url, '_blank', 'noopener');
  }

  function restoreSavedDeviceId() {
    const saved = localStorage.getItem('pc_dashboard_device_id');
    if (saved) {
      $('deviceIdInput').value = saved;
    }
  }

  function bindEvents() {
    $('btnLogin').addEventListener('click', login);
    $('btnRegister').addEventListener('click', register);
    $('btnLogout').addEventListener('click', logout);
    $('btnLoadDevice').addEventListener('click', loadDevice);
    $('btnSaveRules').addEventListener('click', saveRules);
    $('btnRefresh').addEventListener('click', refreshDevice);
    $('btnBlockAllBrowsers').addEventListener('click', addCommonBrowsers);
    $('btnClearRules').addEventListener('click', clearRules);

    $('btnAddCommonDomains').addEventListener('click', addCommonDomains);
    $('btnSaveWebFilter').addEventListener('click', saveWebFilterRules);
    $('btnSaveLocationRule').addEventListener('click', saveLocationRule);
    $('btnOpenMap').addEventListener('click', openMap);

    $('passwordInput').addEventListener('keydown', (e) => {
      if (e.key === 'Enter') login();
    });
    $('deviceIdInput').addEventListener('keydown', (e) => {
      if (e.key === 'Enter') loadDevice();
    });
  }

  // -------------------------
  // Boot
  // -------------------------
  function boot() {
    bindEvents();
    restoreSavedDeviceId();

    if (!initFirebase()) return;

    firebase.auth().onAuthStateChanged(onAuthChanged);
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', boot);
  } else {
    boot();
  }
})();
