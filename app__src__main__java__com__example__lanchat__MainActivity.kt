package com.example.lanchat

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

data class ChatMessage(
    val sender: String,
    val text: String,
    val time: String,
    val isMine: Boolean
)

class ChatAdapter(private val items: MutableList<ChatMessage>) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_SENT = 1
        private const val TYPE_RECEIVED = 2
    }

    override fun getItemViewType(position: Int): Int {
        return if (items[position].isMine) TYPE_SENT else TYPE_RECEIVED
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_SENT) {
            val view = inflater.inflate(R.layout.item_message_sent, parent, false)
            SentHolder(view)
        } else {
            val view = inflater.inflate(R.layout.item_message_received, parent, false)
            ReceivedHolder(view)
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val msg = items[position]
        if (holder is SentHolder) {
            holder.tvText.text = msg.text
            holder.tvTime.text = msg.time
        } else if (holder is ReceivedHolder) {
            holder.tvSender.text = msg.sender
            holder.tvText.text = msg.text
            holder.tvTime.text = msg.time
        }
    }

    class SentHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvText: TextView = view.findViewById(R.id.tvMsgText)
        val tvTime: TextView = view.findViewById(R.id.tvMsgTime)
    }

    class ReceivedHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvSender: TextView = view.findViewById(R.id.tvMsgSender)
        val tvText: TextView = view.findViewById(R.id.tvMsgText)
        val tvTime: TextView = view.findViewById(R.id.tvMsgTime)
    }
}

class MainActivity : AppCompatActivity() {

    private val port = 8080

    private lateinit var tvLocalIp: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvStatusDetail: TextView
    private lateinit var etUsername: EditText
    private lateinit var etTargetIp: EditText
    private lateinit var btnHost: MaterialButton
    private lateinit var btnJoin: MaterialButton
    private lateinit var rvMessages: RecyclerView
    private lateinit var etMessage: EditText
    private lateinit var btnSend: MaterialButton

    private val messages = mutableListOf<ChatMessage>()
    private lateinit var adapter: ChatAdapter

    private class Conn(val socket: Socket, val writer: PrintWriter)

    // Host: banyak teman bisa gabung. Join: hanya 1 koneksi (ke host).
    private val conns = CopyOnWriteArrayList<Conn>()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var isHost = false

    // Penanda generasi koneksi: thread lama tidak boleh mengubah UI koneksi baru
    @Volatile
    private var connectionId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvLocalIp = findViewById(R.id.tvLocalIp)
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvStatusDetail = findViewById(R.id.tvStatusDetail)
        etUsername = findViewById(R.id.etUsername)
        etTargetIp = findViewById(R.id.etTargetIp)
        btnHost = findViewById(R.id.btnHost)
        btnJoin = findViewById(R.id.btnJoin)
        rvMessages = findViewById(R.id.rvMessages)
        etMessage = findViewById(R.id.etMessage)
        btnSend = findViewById(R.id.btnSend)

        adapter = ChatAdapter(messages)
        rvMessages.layoutManager = LinearLayoutManager(this).apply {
            stackFromEnd = true
        }
        rvMessages.adapter = adapter

        refreshLocalIp()

        btnHost.setOnClickListener {
            refreshLocalIp()
            startHostServer()
        }

        btnJoin.setOnClickListener {
            val hostIp = etTargetIp.text.toString().trim()
            if (hostIp.isEmpty()) {
                updateStatus("Error", "Masukkan IP Host terlebih dahulu!")
            } else {
                connectToHost(hostIp)
            }
        }

        btnSend.setOnClickListener {
            val msg = etMessage.text.toString().trim()
            if (msg.isNotEmpty()) {
                if (sendMessage(msg)) etMessage.setText("")
            }
        }
    }

    private fun refreshLocalIp() {
        val localIp = getLocalIpAddress() ?: "Tidak terdeteksi (aktifkan Wi-Fi/Hotspot)"
        tvLocalIp.text = "IP HP ini: $localIp • Port $port"
    }

    // ---------- Host ----------
    private fun startHostServer() {
        closeConnections()
        val id = connectionId
        isHost = true
        updateStatus("Menunggu", "Host aktif di port $port, menunggu teman gabung...")

        thread(start = true) {
            val server: ServerSocket
            try {
                server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
            } catch (e: Exception) {
                ui(id) { updateStatus("Gagal", "Host tidak bisa dibuka: ${e.message ?: "error"}") }
                return@thread
            }
            serverSocket = server

            try {
                while (id == connectionId) {
                    val client = server.accept()
                    val conn = Conn(client, PrintWriter(client.getOutputStream(), true))
                    conns.add(conn)
                    val ip = client.inetAddress.hostAddress
                    ui(id) {
                        updateStatus("Online", "${conns.size} perangkat terhubung")
                        addMessage("Sistem", "Perangkat $ip bergabung ke room.", false)
                    }
                    thread(start = true) { listenToConn(conn, "Teman", id) }
                }
            } catch (e: Exception) {
                ui(id) { updateStatus("Offline", "Host berhenti: ${e.message ?: "error"}") }
            }
        }
    }

    // ---------- Join ----------
    private fun connectToHost(hostIp: String) {
        closeConnections()
        val id = connectionId
        isHost = false
        updateStatus("Menghubungkan", "Menyambungkan ke $hostIp:$port...")

        thread(start = true) {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(hostIp, port), 5000)
                val conn = Conn(socket, PrintWriter(socket.getOutputStream(), true))
                if (id != connectionId) {
                    socket.close()
                    return@thread
                }
                conns.add(conn)
                ui(id) {
                    updateStatus("Online", "Terhubung ke Host $hostIp:$port")
                    addMessage("Sistem", "Berhasil masuk ke room $hostIp.", false)
                }
                listenToConn(conn, "Host", id)
            } catch (e: Exception) {
                ui(id) {
                    updateStatus("Gagal", "Tidak bisa terhubung: ${e.message ?: "cek IP & Wi-Fi sama"}")
                }
            }
        }
    }

    private fun listenToConn(conn: Conn, fallbackName: String, id: Int) {
        try {
            val reader = BufferedReader(InputStreamReader(conn.socket.getInputStream()))
            while (true) {
                val raw = reader.readLine() ?: break
                val parts = raw.split("|", limit = 2)
                val senderName = if (parts.size == 2 && parts[0].isNotBlank()) parts[0] else fallbackName
                val content = decode(if (parts.size == 2) parts[1] else raw)

                // Host meneruskan pesan ke teman lain (room group chat)
                if (isHost) broadcast(raw, except = conn)

                ui(id) { addMessage(senderName, content, false) }
            }
        } catch (e: Exception) {
            // koneksi terputus
        } finally {
            conns.remove(conn)
            try { conn.socket.close() } catch (e: Exception) { }
            ui(id) {
                if (isHost) {
                    if (conns.isEmpty()) updateStatus("Menunggu", "Semua teman keluar, menunggu gabung...")
                    else updateStatus("Online", "${conns.size} perangkat terhubung")
                } else {
                    updateStatus("Offline", "Koneksi terputus")
                }
            }
        }
    }

    // ---------- Kirim ----------
    private fun sendMessage(message: String): Boolean {
        if (conns.isEmpty()) {
            updateStatus("Offline", "Belum terhubung ke perangkat lain!")
            return false
        }

        // "|" dipakai sebagai pemisah nama dan pesan
        val myName = etUsername.text.toString().replace("|", "").trim().ifEmpty { "Saya" }
        val payload = "$myName|${encode(message)}"

        addMessage(myName, message, true)
        thread(start = true) { broadcast(payload, except = null) }
        return true
    }

    private fun broadcast(line: String, except: Conn?) {
        for (c in conns) {
            if (c === except) continue
            c.writer.println(line)
            if (c.writer.checkError()) {
                conns.remove(c)
                try { c.socket.close() } catch (e: Exception) { }
            }
        }
    }

    // Pesan multi-baris dikirim 1 baris: \n -> "\\n", backslash di-escape
    private fun encode(t: String): String =
        t.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n")

    private fun decode(t: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < t.length) {
            val ch = t[i]
            if (ch == '\\' && i + 1 < t.length) {
                sb.append(if (t[i + 1] == 'n') '\n' else t[i + 1])
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    // ---------- UI helper ----------
    private fun ui(id: Int, block: () -> Unit) {
        runOnUiThread {
            if (id == connectionId && !isFinishing && !isDestroyed) block()
        }
    }

    private fun addMessage(sender: String, text: String, isMine: Boolean) {
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        messages.add(ChatMessage(sender, text, time, isMine))
        adapter.notifyItemInserted(messages.size - 1)
        rvMessages.scrollToPosition(messages.size - 1)
    }

    private fun updateStatus(badge: String, detail: String) {
        tvStatusBadge.text = badge
        tvStatusDetail.text = detail
    }

    private fun closeConnections() {
        connectionId++
        val oldConns = conns.toList()
        conns.clear()
        val oldServer = serverSocket
        serverSocket = null
        // Tutup di thread lain: menutup socket di main thread bisa kena NetworkOnMainThread
        thread(start = true) {
            for (c in oldConns) {
                try { c.writer.close() } catch (e: Exception) { }
                try { c.socket.close() } catch (e: Exception) { }
            }
            try { oldServer?.close() } catch (e: Exception) { }
        }
    }

    // Utamakan interface Wi-Fi / hotspot (wlan, ap, swlan), bukan data seluler
    private fun getLocalIpAddress(): String? {
        var fallback: String? = null
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (interfaces.hasMoreElements()) {
                val intf = interfaces.nextElement()
                if (intf.isLoopback || !intf.isUp) continue
                val addr = intf.inetAddresses.toList()
                    .firstOrNull { !it.isLoopbackAddress && it is Inet4Address } ?: continue
                val name = intf.name.lowercase(Locale.ROOT)
                if (name.startsWith("wlan") || name.startsWith("ap") || name.startsWith("swlan")) {
                    return addr.hostAddress
                }
                if (fallback == null) fallback = addr.hostAddress
            }
        } catch (e: Exception) {
        }
        return fallback
    }

    override fun onDestroy() {
        super.onDestroy()
        closeConnections()
    }
}
