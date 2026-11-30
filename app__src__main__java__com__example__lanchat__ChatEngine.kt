package com.example.lanchat

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Mesin chat. Hidup di dalam ChatService (layanan latar belakang), jadi tetap menerima pesan
 * walaupun layar aplikasi ditutup. Semua perubahan data dilakukan di main thread.
 */
object ChatEngine {
    const val PORT = 8080
    const val CH_MSG = "pesan"
    const val CH_STATUS = "status"
    const val NOTIF_STATUS_ID = 1

    private val main = Handler(Looper.getMainLooper())
    private lateinit var app: Context
    private var loaded = false

    val convs = LinkedHashMap<String, Conversation>()
    private val retryJobs = HashMap<String, Runnable>()
    private const val RETRY_MS = 5000L

    private var serverSocket: ServerSocket? = null
    private var listenerGen = 0

    @Volatile
    var listening = false
        private set

    @Volatile
    var listenError: String? = null
        private set

    /** true bila layar aplikasi sedang tampil di depan. */
    @Volatile
    var uiVisible = false

    /** IP chat yang sedang terbuka di layar. */
    var openIp: String? = null

    var onChanged: (() -> Unit)? = null
    var onNewChat: ((String) -> Unit)? = null

    private val saveRunnable = Runnable { saveNow() }

    /** Wajib dipanggil sekali sebelum yang lain. Aman dipanggil berkali-kali. */
    fun init(ctx: Context) {
        if (loaded) return
        loaded = true
        app = ctx.applicationContext
        createChannels()
        loadNow()
        for (c in convs.values) if (hasUndelivered(c)) scheduleRetry(c)
    }

    fun isServing(): Boolean = serverSocket != null

    internal fun appCtx(): Context = app

    fun deviceId(): String = Prefs.getDeviceId(app)

    private fun changed() {
        onChanged?.invoke()
        main.removeCallbacks(saveRunnable)
        main.postDelayed(saveRunnable, 400)
    }

    fun myName(): String =
        Prefs.getUsername(app).replace("|", "").replace(Regex("\\s+"), " ").trim().ifEmpty { "Saya" }

    private fun savedName(ip: String): String =
        Prefs.getHosts(app).firstOrNull { it.ip == ip }?.name ?: ""

    fun localIp(): String? {
        var fallback: String? = null
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (intf.isLoopback || !intf.isUp) continue
                val addr = intf.inetAddresses.toList()
                    .firstOrNull { !it.isLoopbackAddress && it is Inet4Address } ?: continue
                val name = intf.name.lowercase()
                if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan")) {
                    return addr.hostAddress
                }
                if (fallback == null) fallback = addr.hostAddress
            }
        } catch (e: Exception) {
        }
        return fallback
    }

    // ---------- Notifikasi ----------
    private fun createChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = app.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, "Status LAN Chat", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_MSG, "Pesan masuk", NotificationManager.IMPORTANCE_HIGH)
        )
    }

    private fun notifyIncoming(c: Conversation, m: ChatMessage) {
        if (uiVisible) return
        try {
            val intent = Intent(app, MainActivity::class.java)
                .putExtra("open_ip", c.ip)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = PendingIntent.getActivity(
                app, c.ip.hashCode(), intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(app, CH_MSG)
                .setSmallIcon(R.drawable.ic_chat)
                .setContentTitle(c.name.ifBlank { c.ip })
                .setContentText(m.text)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            NotificationManagerCompat.from(app).notify(c.ip.hashCode(), n)
        } catch (e: SecurityException) {
            // izin notifikasi belum diberikan
        }
    }

    // ---------- Penyimpanan riwayat (terenkripsi) ----------
    private fun dbFile() = File(app.filesDir, "chats.bin")

    private fun saveNow() {
        try {
            val arr = JSONArray()
            for (c in convs.values) {
                val msgs = JSONArray()
                for (m in c.messages) {
                    msgs.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("sender", m.sender)
                            .put("text", m.text)
                            .put("time", m.time)
                            .put("mine", m.isMine)
                            .put("status", m.status)
                            .put("readSent", m.readSent)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("ip", c.ip)
                        .put("name", c.name)
                        .put("deviceId", c.deviceId)
                        .put("unread", c.unread)
                        .put("lastActive", c.lastActive)
                        .put("lastPreview", c.lastPreview)
                        .put("lastTime", c.lastTime)
                        .put("messages", msgs)
                )
            }
            val sealed = Crypto.sealLocal(arr.toString().toByteArray(Charsets.UTF_8))
            val tmp = File(app.filesDir, "chats.tmp")
            tmp.writeBytes(sealed)
            tmp.renameTo(dbFile())
        } catch (e: Exception) {
            // gagal simpan: data di memori tetap jalan
        }
    }

    private fun loadNow() {
        try {
            val f = dbFile()
            if (!f.exists()) return
            val plain = Crypto.openLocal(f.readBytes()) ?: return
            val arr = JSONArray(String(plain, Charsets.UTF_8))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val c = Conversation(o.getString("ip"), o.optString("name"))
                c.deviceId = o.optString("deviceId")
                c.unread = o.optInt("unread")
                c.lastActive = o.optLong("lastActive")
                c.lastPreview = o.optString("lastPreview")
                c.lastTime = o.optString("lastTime")
                val msgs = o.getJSONArray("messages")
                for (j in 0 until msgs.length()) {
                    val m = msgs.getJSONObject(j)
                    c.messages.add(
                        ChatMessage(
                            m.getString("id"),
                            m.getString("sender"),
                            m.getString("text"),
                            m.getString("time"),
                            m.getBoolean("mine"),
                            m.optInt("status"),
                            m.optBoolean("readSent")
                        )
                    )
                }
                convs[c.ip] = c
            }
        } catch (e: Exception) {
            // file rusak: mulai dari kosong
        }
    }

    // ---------- Menerima (layanan selalu mendengarkan) ----------
    fun startListening() {
        if (listening) return
        listening = true
        listenError = null
        val gen = ++listenerGen

        thread(start = true) {
            // Port bisa sebentar terpakai sesi sebelumnya, jadi coba beberapa kali
            var server: ServerSocket? = null
            var lastError: Exception? = null
            for (attempt in 1..6) {
                if (gen != listenerGen) return@thread
                try {
                    server = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(PORT))
                    }
                    break
                } catch (e: Exception) {
                    lastError = e
                    Thread.sleep(1000)
                }
            }
            val s = server
            if (s == null) {
                val msg = lastError?.message ?: "error"
                main.post {
                    listening = false
                    listenError = if (msg.contains("in use", ignoreCase = true)) {
                        "port $PORT dipakai aplikasi lain. Pengaturan > Aplikasi > LAN Chat > Paksa berhenti, lalu buka lagi"
                    } else {
                        msg
                    }
                    changed()
                }
                return@thread
            }
            serverSocket = s
            main.post {
                listenError = null
                changed()
            }
            try {
                while (gen == listenerGen) {
                    val client = s.accept()
                    handleIncoming(client)
                }
            } catch (e: Exception) {
                // server ditutup
            } finally {
                if (gen == listenerGen) {
                    main.post {
                        listening = false
                        serverSocket = null
                        changed()
                    }
                }
            }
        }
    }

    fun stopListening() {
        listenerGen++
        listening = false
        val s = serverSocket
        serverSocket = null
        thread(start = true) {
            try { s?.close() } catch (e: Exception) { }
        }
    }

    private class Session(val conn: Conn, val peerName: String, val peerId: String, val reader: BufferedReader)

    /** Teman menyambung ke HP ini: jabat tangan, kunci sesi, lalu baca pesannya. */
    private fun handleIncoming(client: Socket) {
        thread(start = true) {
            try {
                client.keepAlive = true
                val w = PrintWriter(client.getOutputStream(), true)
                val r = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
                client.soTimeout = 5000

                val first = r.readLine() ?: throw IllegalStateException("kosong")
                // Cek status dari tab Kontak: jawab tanpa membuat chat
                if (first == PING) {
                    w.println("$PONG|${myName()}|${deviceId()}")
                    closeQuietly(client)
                    return@thread
                }
                val parts = first.split("|")
                if (parts.size < 3 || parts[0] != HELLO) throw IllegalStateException("bukan LAN Chat")

                val peerName = parts[1]
                val peerId = ""
                val peerPub = Crypto.decodePub(parts[2])
                val kp = Crypto.newKeyPair()
                w.println("$WELCOME|${myName()}|${Crypto.encodePub(kp.public)}")
                client.soTimeout = 0

                val ip = client.inetAddress.hostAddress ?: throw IllegalStateException("ip")
                val conn = Conn(
                    client, w,
                    Crypto.sessionKey(kp, peerPub),
                    Crypto.verifyCode(kp.public, peerPub)
                )
                main.post { acceptIncoming(ip, peerName, peerId, conn) }
                readLoop(ip, conn, r)
            } catch (e: Exception) {
                closeQuietly(client)
            }
        }
    }

    private fun acceptIncoming(ip: String, peerName: String, peerId: String, conn: Conn) {
        // IP yang diklaim sudah dipakai teman lain yang ID-nya beda: jangan ditimpa
        val taken = convs[ip]
        if (taken != null && taken.deviceId.isNotBlank() && peerId.isNotBlank() && taken.deviceId != peerId) {
            closeQuietly(conn.socket)
            return
        }
        reconcile(ip, peerName, peerId)
        val c = convs.getOrPut(ip) { Conversation(ip, peerName.ifBlank { savedName(ip) }) }
        if (peerName.isNotBlank()) c.name = peerName
        if (peerId.isNotBlank()) c.deviceId = peerId
        Prefs.addHost(app, ip, c.name, peerId)
        attach(c, conn)
        addSystem(c, "${c.name} terhubung. Kode verifikasi: ${conn.code}")
        sendWho(conn)
        onNewChat?.invoke(ip)
    }

    // ---------- Mengirim ----------
    /** Dipanggil dari UI. Pesan langsung tampil; kalau teman offline, ditahan dan dikirim saat tersambung. */
    fun sendText(ip: String, text: String): Boolean {
        val c = convs[ip] ?: return false
        appendMessage(c, ChatMessage(UUID.randomUUID().toString(), myName(), text, nowHm(), true, 0))
        if (c.conn != null) flushOutbox(c) else connectNow(c)
        changed()
        return true
    }

    private fun msgJson(m: ChatMessage): JSONObject =
        JSONObject().put("t", "msg").put("id", m.id).put("name", m.sender).put("text", m.text)

    /** Kirim pesan yang menunggu, urut. Setiap pesan diberi status 1 sebelum dikirim agar tidak terkirim dobel. */
    private fun flushOutbox(c: Conversation) {
        val conn = c.conn ?: return
        val batch = c.messages.filter { it.isMine && it.status == 0 }
        if (batch.isEmpty()) return
        batch.forEach { it.status = 1 }
        thread(start = true) {
            val sentIds = HashSet<String>()
            var failed = false
            for (m in batch) {
                val ok = try {
                    conn.writer.println(Crypto.seal(conn.key, msgJson(m).toString()))
                    !conn.writer.checkError()
                } catch (e: Exception) {
                    false
                }
                if (!ok) {
                    failed = true
                    break
                }
                sentIds.add(m.id)
            }
            main.post {
                batch.filter { !sentIds.contains(it.id) }.forEach { it.status = 0 }
                changed()
            }
            if (failed) closeQuietly(conn.socket)
        }
    }

    private fun sendControl(conn: Conn, obj: JSONObject) {
        thread(start = true) {
            try {
                conn.writer.println(Crypto.seal(conn.key, obj.toString()))
            } catch (e: Exception) {
            }
        }
    }

    /** Dipanggil saat chat dibuka: beri tahu teman bahwa pesannya sudah dibaca. */
    fun markChatRead(ip: String) {
        val c = convs[ip] ?: return
        c.unread = 0
        val conn = c.conn
        if (conn != null) {
            for (m in c.messages) {
                if (!m.isMine && !m.readSent && !m.id.startsWith("sys")) {
                    m.readSent = true
                    sendControl(conn, JSONObject().put("t", "read").put("id", m.id))
                }
            }
        }
        changed()
    }

    // ---------- Membaca ----------
    private fun readLoop(ip: String, conn: Conn, reader: BufferedReader) {
        try {
            while (true) {
                val line = reader.readLine() ?: break
                if (line.startsWith("\u0001")) continue
                val plain = Crypto.open(conn.key, line) ?: continue
                val o = JSONObject(plain)
                val id = o.getString("id")
                when (o.getString("t")) {
                    "msg" -> {
                        val name = o.getString("name")
                        val text = o.getString("text")
                        main.post { onRemoteMsg(ip, conn, id, name, text) }
                    }
                    "ack" -> main.post { setStatus(ip, conn, id, 2) }
                    "read" -> main.post { setStatus(ip, conn, id, 3) }
                    "who" -> {
                        val dev = o.optString("dev")
                        val rip = o.optString("ip")
                        main.post { onPeerWho(conn, dev, rip) }
                    }
                }
            }
        } catch (e: Exception) {
            // koneksi terputus
        } finally {
            closeQuietly(conn.socket)
            main.post {
                val c = convOf(conn, ip)
                if (c != null) dropConn(c, conn, "Terputus dari ${c.name.ifBlank { c.ip }}.")
            }
        }
    }

    /** Chat yang memegang sambungan ini (IP chat bisa berpindah setelah teman dikenali lewat Device ID). */
    private fun convOf(conn: Conn, fallbackIp: String): Conversation? =
        convs.values.firstOrNull { it.conn === conn } ?: convs[fallbackIp]

    private fun onRemoteMsg(ip: String, conn: Conn, id: String, name: String, text: String) {
        val c = convOf(conn, ip) ?: return
        // Terima dulu (ack), walaupun pesan ini ternyata duplikat dari pengiriman ulang
        sendControl(conn, JSONObject().put("t", "ack").put("id", id))
        if (c.messages.any { it.id == id }) return

        val m = appendMessage(c, ChatMessage(id, name, text, nowHm(), false))
        if (uiVisible && openIp == c.ip) {
            m.readSent = true
            sendControl(conn, JSONObject().put("t", "read").put("id", id))
        } else {
            c.unread++
            notifyIncoming(c, m)
        }
        changed()
    }

    private fun setStatus(ip: String, conn: Conn, id: String, status: Int) {
        val c = convOf(conn, ip) ?: return
        val m = c.messages.firstOrNull { it.id == id && it.isMine } ?: return
        if (m.status < status) m.status = status
        changed()
    }

    // ---------- Sambungan ----------
    private fun attach(c: Conversation, conn: Conn) {
        val old = c.conn
        c.conn = conn
        c.connecting = false
        if (old != null && old !== conn) thread(start = true) { closeQuietly(old.socket) }
        // Pesan yang sempat "terkirim" tapi belum diterima ulang dikirim lagi. Teman membuang duplikatnya.
        c.messages.filter { it.isMine && it.status == 1 }.forEach { it.status = 0 }
        flushOutbox(c)
        if (openIp == c.ip) markChatRead(c.ip)
        changed()
    }

    private fun dropConn(c: Conversation, conn: Conn, reason: String) {
        if (c.conn === conn) {
            c.conn = null
            addSystem(c, reason)
        }
        if (hasUndelivered(c)) scheduleRetry(c)
        changed()
    }

    private fun hasUndelivered(c: Conversation): Boolean = c.messages.any { it.isMine && it.status < 2 }

    /** Sambung ke teman di background. Kalau gagal dan ada pesan tertahan, coba lagi diam-diam. */
    fun connectNow(c: Conversation) {
        if (c.conn != null || c.connecting) return
        c.connecting = true
        changed()
        val me = myName()
        thread(start = true) {
            try {
                val s = dial(c.ip, me)
                main.post {
                    if (s.peerName.isNotBlank()) c.name = s.peerName
                    Prefs.addHost(app, c.ip, s.peerName)
                    attach(c, s.conn)
                    addSystem(c, "Terhubung dengan ${c.name}. Kode verifikasi: ${s.conn.code}")
                    sendWho(s.conn)
                }
                readLoop(c.ip, s.conn, s.reader)
            } catch (e: Exception) {
                main.post {
                    c.connecting = false
                    if (hasUndelivered(c)) {
                        scheduleRetry(c)
                    } else {
                        addSystem(c, "Tidak bisa terhubung ke ${c.ip}. Pastikan aplikasi LAN Chat terbuka di HP itu dan Wi-Fi-nya sama.")
                    }
                    changed()
                }
            }
        }
    }

    /** Sambungan + jabat tangan + kunci sesi. Dipanggil dari background thread. */
    private fun dial(ip: String, me: String): Session {
        val kp = Crypto.newKeyPair()
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(ip, PORT), 5000)
            socket.keepAlive = true
            val w = PrintWriter(socket.getOutputStream(), true)
            val r = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            socket.soTimeout = 4000
            w.println("$HELLO|$me|${Crypto.encodePub(kp.public)}")
            val reply = try {
                r.readLine()
            } catch (e: SocketTimeoutException) {
                null
            } ?: throw IllegalStateException("tidak menjawab")
            val parts = reply.split("|")
            if (parts.size < 3 || parts[0] != WELCOME) {
                throw IllegalStateException("aplikasi di $ip tidak menjawab")
            }
            val peerPub = Crypto.decodePub(parts[2])
            socket.soTimeout = 0
            val conn = Conn(socket, w, Crypto.sessionKey(kp, peerPub), Crypto.verifyCode(kp.public, peerPub))
            return Session(conn, parts[1], "", r)
        } catch (e: Exception) {
            closeQuietly(socket)
            throw e
        }
    }

    private fun scheduleRetry(c: Conversation) {
        if (retryJobs.containsKey(c.ip)) return
        val job = Runnable {
            retryJobs.remove(c.ip)
            if (!hasUndelivered(c)) return@Runnable
            if (c.conn == null) connectNow(c) else flushOutbox(c)
        }
        retryJobs[c.ip] = job
        main.postDelayed(job, RETRY_MS)
    }

    // ---------- Device ID: teman pindah IP ----------
    /** Pindahkan chat ke IP baru. Gagal (false) bila IP itu sudah dipakai teman lain yang ID-nya beda. */
    private fun rekey(c: Conversation, newIp: String): Boolean {
        val oldIp = c.ip
        if (oldIp == newIp) return true
        val other = convs[newIp]
        if (other != null) {
            if (other.deviceId.isNotBlank() && other.deviceId != c.deviceId) return false
            if (other.name.isNotBlank()) c.name = other.name
            c.messages.addAll(other.messages)
            c.unread += other.unread
            if (other.conn != null && c.conn == null) c.conn = other.conn
            if (other.lastActive > c.lastActive) {
                c.lastActive = other.lastActive
                c.lastPreview = other.lastPreview
                c.lastTime = other.lastTime
            }
            convs.remove(newIp)
        }
        convs.remove(oldIp)
        retryJobs.remove(oldIp)?.let { main.removeCallbacks(it) }
        c.ip = newIp
        convs[newIp] = c
        if (openIp == oldIp) openIp = newIp
        return true
    }

    /** Teman dengan ID ini sudah kami kenal di IP lain: pindahkan kontak dan chat-nya ke IP baru. */
    private fun reconcile(ip: String, name: String, id: String) {
        if (id.isBlank()) return
        val savedOther = Prefs.getHosts(app).firstOrNull { it.deviceId == id && it.ip != ip }
        val convOther = convs.values.firstOrNull { it.deviceId == id && it.ip != ip }
        val oldIp = convOther?.ip ?: savedOther?.ip ?: return
        if (convOther != null) {
            convOther.deviceId = id
            if (!rekey(convOther, ip)) return
        }
        Prefs.moveHost(app, oldIp, ip, name, id)
    }

    /** Hasil pencarian jaringan: HP dengan ID ini ditemukan di IP ini. Dipanggil di main thread. */
    fun onDiscovered(ip: String, name: String, id: String) {
        if (id.isBlank() || id == deviceId()) return
        val hosts = Prefs.getHosts(app)
        val byId = hosts.firstOrNull { it.deviceId == id }
        if (byId != null) {
            if (byId.ip != ip) adoptIp(byId.ip, ip, name, id)
            return
        }
        // Kontak lama (dibuat sebelum ada Device ID): cocokkan lewat nama bila hanya ada satu yang cocok
        val legacy = hosts.filter { it.deviceId.isBlank() && it.name.equals(name, ignoreCase = true) }
        if (legacy.size == 1) adoptIp(legacy[0].ip, ip, name, id)
    }

    private fun adoptIp(oldIp: String, newIp: String, name: String, id: String) {
        val c = convs[oldIp]
        if (c != null) {
            c.deviceId = id
            if (!rekey(c, newIp)) return
        }
        Prefs.moveHost(app, oldIp, newIp, name, id)
        val moved = convs[newIp]
        if (moved != null) {
            if (oldIp != newIp) addSystem(moved, "${moved.name.ifBlank { newIp }} ditemukan di alamat baru: $newIp")
            if (moved.conn == null && hasUndelivered(moved)) connectNow(moved)
        }
        changed()
    }

    private var netJob: Runnable? = null

    /** Jaringan HP ini berubah (pindah pemancar, WiFi hidup lagi, dll). Dipanggil dari thread mana saja. */
    fun onNetworkChanged() {
        main.post {
            netJob?.let { main.removeCallbacks(it) }
            val job = Runnable {
                netJob = null
                for (c in convs.values.toList()) {
                    if (c.conn == null && hasUndelivered(c)) connectNow(c)
                }
            }
            netJob = job
            main.postDelayed(job, 3000)
        }
    }

    // ---------- Device ID lewat pesan terenkripsi (kompatibel dengan versi lama) ----------
    private fun sendWho(conn: Conn) {
        sendControl(
            conn,
            JSONObject().put("t", "who").put("id", "who-" + UUID.randomUUID())
                .put("dev", deviceId()).put("ip", localIp() ?: "")
        )
    }

    private val ipRegex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /** Teman memperkenalkan diri: simpan Device ID-nya dan pakai IP aslinya (bukan IP router/NAT). */
    private fun onPeerWho(conn: Conn, dev: String, reportedIp: String) {
        val c = convs.values.firstOrNull { it.conn === conn } ?: return
        if (dev.isBlank()) return
        if (c.deviceId.isNotBlank() && c.deviceId != dev) {
            // IP ini sekarang dipakai HP lain, bukan teman yang tersimpan
            addSystem(c, "HP di alamat ${c.ip} bukan ${c.name.ifBlank { "teman ini" }} lagi. Sambungan ditutup.")
            thread(start = true) { closeQuietly(conn.socket) }
            changed()
            return
        }
        c.deviceId = dev
        val target = if (ipRegex.matches(reportedIp) && reportedIp != c.ip) reportedIp else c.ip
        val oldIp = c.ip
        if (target != oldIp && rekey(c, target)) {
            Prefs.moveHost(app, oldIp, target, c.name, dev)
        } else {
            Prefs.addHost(app, c.ip, c.name, dev)
        }
        changed()
    }

    // ---------- Aksi dari UI ----------
    /** Mulai chat dengan IP ini (bisa juga untuk teman yang sudah ada). */
    fun startChat(ip: String): Conversation {
        Prefs.setLastIp(app, ip)
        val c = convs.getOrPut(ip) { Conversation(ip, savedName(ip)) }
        connectNow(c)
        changed()
        return c
    }

    fun disconnect(c: Conversation) {
        val conn = c.conn ?: return
        c.conn = null
        addSystem(c, "Kamu memutuskan koneksi.")
        thread(start = true) { closeQuietly(conn.socket) }
        changed()
    }

    fun disconnectAll() {
        val live = convs.values.mapNotNull { c ->
            val conn = c.conn
            c.conn = null
            conn
        }
        thread(start = true) { live.forEach { closeQuietly(it.socket) } }
        changed()
    }

    fun clearHistory(c: Conversation) {
        c.messages.clear()
        c.lastPreview = ""
        c.lastTime = ""
        c.unread = 0
        changed()
    }

    fun clearAllHistory() {
        for (c in convs.values) {
            c.messages.clear()
            c.lastPreview = ""
            c.lastTime = ""
            c.unread = 0
        }
        changed()
    }

    // ---------- Util pesan ----------
    private fun appendMessage(c: Conversation, m: ChatMessage): ChatMessage {
        c.messages.add(m)
        val base = if (m.isMine) "Kamu: ${m.text}" else m.text
        c.lastPreview = (if (m.sender == "Sistem") m.text else base).replace("\n", " ")
        c.lastTime = m.time
        c.lastActive = System.currentTimeMillis()
        return m
    }

    private fun addSystem(c: Conversation, text: String) {
        appendMessage(c, ChatMessage("sys-" + UUID.randomUUID(), "Sistem", text, nowHm(), false))
    }
}
