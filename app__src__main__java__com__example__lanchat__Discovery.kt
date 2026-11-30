package com.example.lanchat

import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Mencari teman yang IP-nya berganti. Memeriksa blok IP di sekitar IP HP ini dan IP kontak
 * (mis. 10.83.0.x sampai 10.83.8.x), bertanya "kamu siapa?" lewat PING, lalu mencocokkan Device ID.
 * Hanya memakai jaringan lokal, tanpa kuota.
 */
object Discovery {
    private const val PROBE_CONNECT_MS = 400
    private const val PROBE_READ_MS = 700
    private const val THREADS = 48
    private const val BLOCK_SPREAD = 3          // blok IP ketiga +/- 3 dari yang dikenal
    private const val MIN_GAP_MS = 20_000L

    private val main = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private var lastStart = 0L

    class Found(val ip: String, val name: String, val id: String)

    /** Dipanggil dari main thread. force=true melewati jeda minimal antar pencarian. */
    fun requestScan(force: Boolean = false, onFinished: (() -> Unit)? = null) {
        val now = System.currentTimeMillis()
        if (running.get()) return
        if (!force && now - lastStart < MIN_GAP_MS) return

        val ctx = ChatEngine.appCtx()
        val myIp = ChatEngine.localIp() ?: return
        val hosts = Prefs.getHosts(ctx)
        val connected = ChatEngine.convs.values.filter { it.conn != null }.map { it.ip }.toSet()
        // Yang perlu dicari: kontak yang belum tersambung
        val targets = hosts.filter { it.ip !in connected }
        if (targets.isEmpty()) return
        if (!running.compareAndSet(false, true)) return
        lastStart = now

        val candidates = buildCandidates(myIp, hosts.map { it.ip })
        val wantedIds = targets.map { it.deviceId }.filter { it.isNotBlank() }.toSet()
        val hasLegacy = targets.any { it.deviceId.isBlank() }
        val myId = ChatEngine.deviceId()

        Thread {
            val found = CopyOnWriteArrayList<Found>()
            val stop = AtomicBoolean(false)
            val pool = Executors.newFixedThreadPool(THREADS)
            try {
                for (ip in candidates) {
                    if (ip == myIp) continue
                    pool.execute {
                        if (stop.get()) return@execute
                        val f = probe(ip) ?: return@execute
                        if (f.id == myId) return@execute
                        found.add(f)
                        // Semua teman ber-ID sudah ketemu dan tidak ada kontak lama: boleh berhenti lebih awal
                        if (!hasLegacy && wantedIds.isNotEmpty() &&
                            found.map { it.id }.toSet().containsAll(wantedIds)
                        ) stop.set(true)
                    }
                }
                pool.shutdown()
                pool.awaitTermination(90, TimeUnit.SECONDS)
            } catch (e: Exception) {
                // dihentikan
            } finally {
                pool.shutdownNow()
            }
            main.post {
                running.set(false)
                for (f in found) ChatEngine.onDiscovered(f.ip, f.name, f.id)
                onFinished?.invoke()
            }
        }.start()
    }

    /** Urutan: blok IP sendiri dan blok kontak dulu, lalu blok di sekitarnya. */
    private fun buildCandidates(myIp: String, saved: List<String>): List<String> {
        val mine = myIp.split(".")
        if (mine.size != 4) return emptyList()
        val prefix = "${mine[0]}.${mine[1]}"
        val primary = LinkedHashSet<Int>()
        mine[2].toIntOrNull()?.let { primary.add(it) }
        for (ip in saved) {
            val p = ip.split(".")
            if (p.size == 4 && "${p[0]}.${p[1]}" == prefix) p[2].toIntOrNull()?.let { primary.add(it) }
        }
        val blocks = LinkedHashSet<Int>(primary)
        for (b in primary) for (d in -BLOCK_SPREAD..BLOCK_SPREAD) {
            val x = b + d
            if (x in 0..255) blocks.add(x)
        }
        val out = ArrayList<String>()
        for (b in blocks) for (h in 1..254) out.add("$prefix.$b.$h")
        return out
    }

    /** Tanya satu IP: kalau LAN Chat terbuka di sana, kembalikan nama dan Device ID-nya. */
    fun probe(ip: String, connectMs: Int = PROBE_CONNECT_MS, readMs: Int = PROBE_READ_MS): Found? {
        val s = Socket()
        return try {
            s.connect(InetSocketAddress(ip, ChatEngine.PORT), connectMs)
            s.soTimeout = readMs
            val w = PrintWriter(s.getOutputStream(), true)
            w.println(PING)
            val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val reply = r.readLine() ?: return null
            if (!reply.startsWith(PONG)) return null
            val p = reply.split("|")
            Found(ip, p.getOrElse(1) { "" }, p.getOrElse(2) { "" })
        } catch (e: Exception) {
            null
        } finally {
            closeQuietly(s)
        }
    }
}
