package com.example.parentalcontrol

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/**
 * MVP web filter berbasis VPN DNS.
 * - Mencegat query DNS (UDP/53) dan memblok domain yang ada di daftar.
 * - Domain lain diteruskan ke upstream DNS.
 *
 * Keterbatasan: ini filter DNS sederhana (bukan inspeksi HTTPS penuh). Cocok sebagai MVP.
 */
class WebFilterVpnService : VpnService() {

    private var vpnInterface: ParcelFileDescriptor? = null
    private var worker: Thread? = null
    private val running = AtomicBoolean(false)
    private val blockedDomains = AtomicReference<Set<String>>(emptySet())

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_RULES -> {
                blockedDomains.set(Prefs.getBlockedDomains(this))
                Log.i(TAG, "Web filter rules refreshed: ${blockedDomains.get().size} domains")
                return START_STICKY
            }
        }

        if (!Prefs.isWebFilterEnabled(this) || !Prefs.isServiceEnabled(this)) {
            stopVpn()
            return START_NOT_STICKY
        }

        blockedDomains.set(Prefs.getBlockedDomains(this))
        startVpn()
        return START_STICKY
    }

    override fun onDestroy() {
        stopVpn()
        super.onDestroy()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    private fun startVpn() {
        if (running.get()) return
        try {
            val builder = Builder()
                .setSession("ParentalControlWebFilter")
                .addAddress(VPN_ADDRESS, 32)
                .addDnsServer(UPSTREAM_DNS)
                .addRoute(UPSTREAM_DNS, 32) // route only DNS traffic to VPN tun
                .setBlocking(true)

            // Prevent VPN loop by excluding our own app
            try {
                builder.addDisallowedApplication(packageName)
            } catch (e: Exception) {
                Log.w(TAG, "addDisallowedApplication failed: ${e.message}")
            }

            val pendingIntent = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setConfigureIntent(pendingIntent)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            vpnInterface = builder.establish()
            if (vpnInterface == null) {
                Log.e(TAG, "Failed to establish VPN interface")
                return
            }

            running.set(true)
            worker = thread(name = "WebFilterVpnThread") { runLoop() }
            Log.i(TAG, "Web filter VPN started")
        } catch (e: Exception) {
            Log.e(TAG, "startVpn error: ${e.message}", e)
            stopVpn()
        }
    }

    private fun stopVpn() {
        running.set(false)
        try { worker?.interrupt() } catch (_: Exception) {}
        try { vpnInterface?.close() } catch (_: Exception) {}
        worker = null
        vpnInterface = null
        Log.i(TAG, "Web filter VPN stopped")
    }

    private fun runLoop() {
        val fd = vpnInterface ?: return
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val packet = ByteArray(32767)

        DatagramSocket().use { upstream ->
            try { protect(upstream) } catch (_: Exception) {}
            upstream.soTimeout = 2000
            val upstreamAddr = InetAddress.getByName(UPSTREAM_DNS)

            while (running.get() && !Thread.interrupted()) {
                val len = try {
                    input.read(packet)
                } catch (_: Exception) {
                    if (running.get()) continue else break
                }
                if (len <= 0) continue

                try {
                    handlePacket(packet, len, upstream, upstreamAddr, output)
                } catch (e: Exception) {
                    // Ignore malformed packets to keep VPN alive
                    Log.d(TAG, "packet handle error: ${e.message}")
                }
            }
        }
    }

    private fun handlePacket(
        packet: ByteArray,
        len: Int,
        upstream: DatagramSocket,
        upstreamAddr: InetAddress,
        output: FileOutputStream
    ) {
        if (len < 20) return
        val version = (packet[0].toInt() ushr 4) and 0xF
        if (version != 4) return // IPv4 only MVP

        val ihl = (packet[0].toInt() and 0x0F) * 4
        if (len < ihl + 8) return
        val protocol = packet[9].toInt() and 0xFF
        if (protocol != 17) return // UDP only

        val srcIp = packet.copyOfRange(12, 16)
        val dstIp = packet.copyOfRange(16, 20)

        val udpOffset = ihl
        val srcPort = readU16(packet, udpOffset)
        val dstPort = readU16(packet, udpOffset + 2)
        val udpLen = readU16(packet, udpOffset + 4)
        if (dstPort != 53) return
        val dnsOffset = udpOffset + 8
        val dnsLen = len - dnsOffset
        if (dnsLen <= 0) return

        val dnsQuery = packet.copyOfRange(dnsOffset, dnsOffset + dnsLen)
        val qName = parseDnsQName(dnsQuery) ?: return
        val blocked = isDomainBlocked(qName)

        val dnsResponse = if (blocked) {
            Log.i(TAG, "Blocked DNS query: $qName")
            buildDnsBlockedResponse(dnsQuery)
        } else {
            forwardDnsQuery(dnsQuery, upstream, upstreamAddr)
        } ?: return

        val responsePacket = buildIpv4UdpPacket(
            srcIp = dstIp, // swap
            dstIp = srcIp,
            srcPort = 53,
            dstPort = srcPort,
            payload = dnsResponse
        )
        synchronized(output) {
            output.write(responsePacket)
            output.flush()
        }
    }

    private fun forwardDnsQuery(query: ByteArray, upstream: DatagramSocket, upstreamAddr: InetAddress): ByteArray? {
        return try {
            val req = DatagramPacket(query, query.size, upstreamAddr, 53)
            upstream.send(req)
            val buf = ByteArray(4096)
            val resp = DatagramPacket(buf, buf.size)
            upstream.receive(resp)
            buf.copyOf(resp.length)
        } catch (e: Exception) {
            Log.d(TAG, "DNS forward failed: ${e.message}")
            null
        }
    }

    private fun isDomainBlocked(domain: String): Boolean {
        val d = Prefs.normalizeDomain(domain)
        if (d.isEmpty()) return false
        val rules = blockedDomains.get()
        for (rule in rules) {
            val r = Prefs.normalizeDomain(rule)
            if (r.isEmpty()) continue
            if (d == r || d.endsWith(".$r")) return true
        }
        return false
    }

    private fun parseDnsQName(dns: ByteArray): String? {
        if (dns.size < 12) return null
        var pos = 12
        val labels = mutableListOf<String>()
        var jumps = 0
        while (pos < dns.size && jumps < 10) {
            val lenByte = dns[pos].toInt() and 0xFF
            if (lenByte == 0) {
                break
            }
            // compression pointer not expected in query name, but handle defensively
            if ((lenByte and 0xC0) == 0xC0) {
                if (pos + 1 >= dns.size) return null
                val ptr = ((lenByte and 0x3F) shl 8) or (dns[pos + 1].toInt() and 0xFF)
                pos = ptr
                jumps++
                continue
            }
            pos += 1
            if (pos + lenByte > dns.size) return null
            val label = String(dns, pos, lenByte, Charsets.US_ASCII)
            labels.add(label)
            pos += lenByte
        }
        return if (labels.isEmpty()) null else labels.joinToString(".").lowercase()
    }

    private fun buildDnsBlockedResponse(query: ByteArray): ByteArray {
        // Copy header + question and set NXDOMAIN response flags
        val out = query.copyOf(query.size)
        if (out.size < 12) return out
        val id0 = out[0]
        val id1 = out[1]
        // Preserve ID, set QR=1, AA=1, RD copied; RCODE=3 (NXDOMAIN)
        val rd = (out[2].toInt() and 0x01)
        out[0] = id0
        out[1] = id1
        out[2] = (0x84 or rd).toByte() // 1000 0100 (QR + AA) | RD
        out[3] = 0x83.toByte()       // RA + RCODE=3
        // ANCOUNT/NSCOUNT/ARCOUNT = 0
        if (out.size >= 12) {
            out[6] = 0; out[7] = 0
            out[8] = 0; out[9] = 0
            out[10] = 0; out[11] = 0
        }
        return out
    }

    private fun buildIpv4UdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipHeaderLen = 20
        val udpHeaderLen = 8
        val totalLen = ipHeaderLen + udpHeaderLen + payload.size
        val buf = ByteBuffer.allocate(totalLen)

        // IPv4 header
        buf.put(0x45.toByte()) // v4, ihl=5
        buf.put(0x00.toByte()) // DSCP/ECN
        buf.putShort(totalLen.toShort())
        buf.putShort(0) // ID
        buf.putShort(0) // flags/frag
        buf.put(64.toByte()) // TTL
        buf.put(17.toByte()) // UDP
        buf.putShort(0) // checksum placeholder
        buf.put(srcIp)
        buf.put(dstIp)

        // UDP header
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort((udpHeaderLen + payload.size).toShort())
        buf.putShort(0) // checksum (optional for IPv4)

        // Payload
        buf.put(payload)

        val arr = buf.array()
        // IP checksum
        val ipCsum = ipChecksum(arr, 0, ipHeaderLen)
        arr[10] = ((ipCsum ushr 8) and 0xFF).toByte()
        arr[11] = (ipCsum and 0xFF).toByte()
        return arr
    }

    private fun ipChecksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0
        var i = offset
        while (i < offset + length - 1) {
            val word = ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            sum += word
            i += 2
        }
        if (i < offset + length) {
            sum += (data[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0) {
            sum = (sum and 0xFFFF) + (sum ushr 16)
        }
        return sum.inv() and 0xFFFF
    }

    private fun readU16(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    companion object {
        private const val TAG = "WebFilterVpnService"
        private const val VPN_ADDRESS = "10.0.0.2"
        private const val UPSTREAM_DNS = "8.8.8.8"

        const val ACTION_STOP = "com.example.parentalcontrol.action.STOP_VPN"
        const val ACTION_REFRESH_RULES = "com.example.parentalcontrol.action.REFRESH_VPN_RULES"
    }
}
