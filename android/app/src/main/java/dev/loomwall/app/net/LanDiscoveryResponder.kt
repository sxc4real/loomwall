package dev.loomwall.app.net

import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Responds to LAN UDP broadcast probes ("LOOMWALL_DISCOVER") on port 38471 so PC
 * exporters can automatically locate this phone without manual IP entry.
 * Intentionally omits the pairing code from broadcast responses for safety.
 */
class LanDiscoveryResponder(
    private val context: Context,
    private val httpPort: Int,
) {
    private val running = AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private var thread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        thread = Thread({
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(DISCOVERY_PORT))
                }
                socket = sock
                val buf = ByteArray(1024)
                while (running.get()) {
                    val pkt = DatagramPacket(buf, buf.size)
                    sock.receive(pkt)
                    val msg = String(pkt.data, 0, pkt.length, Charsets.UTF_8).trim()
                    if (msg.startsWith("LOOMWALL_DISCOVER")) {
                        val version = try {
                            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "unknown"
                        } catch (_: Throwable) {
                            "unknown"
                        }
                        val replyJson = JSONObject()
                            .put("service", "loomwall")
                            .put("name", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                            .put("host", NetworkUtils.getLocalIpv4(context))
                            .put("port", httpPort)
                            .put("version", version)
                            .toString()
                            .toByteArray(Charsets.UTF_8)
                        val reply = DatagramPacket(replyJson, replyJson.size, pkt.address, pkt.port)
                        sock.send(reply)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                running.set(false)
                try { socket?.close() } catch (_: Throwable) {}
                socket = null
            }
        }, "LoomWall-Discovery").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        try { socket?.close() } catch (_: Throwable) {}
        socket = null
    }

    companion object {
        const val DISCOVERY_PORT = 38471
    }
}
