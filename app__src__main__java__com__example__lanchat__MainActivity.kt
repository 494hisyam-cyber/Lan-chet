package com.example.lanchat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

// Pesan kontrol (tidak ditampilkan sebagai chat)
private const val HELLO = "\u0001HELLO"
private const val WELCOME = "\u0001WELCOME"
private const val PING = "\u0001PING"
private const val PONG = "\u0001PONG"

private const val PAGE_LIST = 0
private const val PAGE_CHAT = 1
private const val PAGE_CONTACTS = 2
private const val PAGE_SETTINGS = 3

private const val COLOR_ACTIVE = "#1ED47F"
private const val COLOR_INACTIVE = "#8FB3A1"

data class ChatMessage(
    val sender: String,
    val text: String,
    val time: String,
    val isMine: Boolean,
    var pending: Boolean = false
)

private class Dialed(val conn: Conn, val peerName: String, val reader: BufferedReader)

private fun closeQuietly(s: Socket) {
    try { s.close() } catch (e: Exception) { }
}

private fun nowHm(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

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
            holder.tvTime.text = if (msg.pending) "Menunggu • ${msg.time}" else msg.time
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

class ContactsAdapter(private val onClick: (SavedHost) -> Unit) :
    RecyclerView.Adapter<ContactsAdapter.VH>() {

    companion object {
        const val ST_UNKNOWN = 0
        const val ST_CHECKING = 1
        const val ST_ONLINE = 2
        const val ST_OFFLINE = 3
    }

    private var items: List<SavedHost> = emptyList()
    private val status = HashMap<String, Int>()

    fun submit(list: List<SavedHost>) {
        items = list
        notifyDataSetChanged()
    }

    fun setStatus(ip: String, st: Int) {
        status[ip] = st
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvAvatar: TextView = v.findViewById(R.id.tvAvatar)
        val tvName: TextView = v.findViewById(R.id.tvName)
        val tvIp: TextView = v.findViewById(R.id.tvIp)
        val tvStatus: TextView = v.findViewById(R.id.tvStatus)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_contact, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = items[position]
        val title = if (c.name.isNotBlank()) c.name else c.ip
        h.tvName.text = title
        h.tvAvatar.text = title.trim().take(1).uppercase(Locale.ROOT)
        h.tvIp.text = c.ip
        when (status[c.ip] ?: ST_UNKNOWN) {
            ST_ONLINE -> {
                h.tvStatus.text = "Online ●"
                h.tvStatus.setTextColor(Color.parseColor(COLOR_ACTIVE))
            }
            ST_OFFLINE -> {
                h.tvStatus.text = "Offline"
                h.tvStatus.setTextColor(Color.parseColor("#6E9483"))
            }
            ST_CHECKING -> {
                h.tvStatus.text = "Memeriksa…"
                h.tvStatus.setTextColor(Color.parseColor(COLOR_INACTIVE))
            }
            else -> h.tvStatus.text = ""
        }
        h.itemView.setOnClickListener { onClick(c) }
    }
}

class MainActivity : AppCompatActivity() {

    private val port = 8080

    // Halaman
    private lateinit var pageList: View
    private lateinit var pageChat: View
    private lateinit var pageContacts: View
    private lateinit var pageSettings: View
    private var currentPage = PAGE_LIST

    // Chat yang sedang terbuka di layar (null bila tidak sedang di halaman chat)
    private var openIp: String? = null

    // Navigasi bawah
    private lateinit var navChat: View
    private lateinit var navContacts: View
    private lateinit var navSettings: View
    private lateinit var navChatIcon: ImageView
    private lateinit var navContactsIcon: ImageView
    private lateinit var navSettingsIcon: ImageView
    private lateinit var navChatText: TextView
    private lateinit var navContactsText: TextView
    private lateinit var navSettingsText: TextView

    // Halaman daftar chat
    private lateinit var tvLocalIp: TextView
    private lateinit var tvListenState: TextView
    private lateinit var etSearch: EditText
    private lateinit var rvChats: RecyclerView
    private lateinit var tvListEmpty: TextView
    private lateinit var convAdapter: ConversationsAdapter

    // Halaman chat
    private lateinit var tvChatTitle: TextView
    private lateinit var tvChatStatus: TextView
    private lateinit var rvMessages: RecyclerView
    private lateinit var etMessage: EditText

    // Halaman kontak
    private lateinit var rvContacts: RecyclerView
    private lateinit var tvContactsEmpty: TextView
    private lateinit var contactsAdapter: ContactsAdapter

    // Halaman pengaturan
    private lateinit var tvProfileAvatar: TextView
    private lateinit var tvProfileName: TextView
    private lateinit var tvProfileSub: TextView

    // Semua chat pribadi, kunci = IP teman. Hanya diubah dari UI thread.
    private val convs = LinkedHashMap<String, Conversation>()

    private val handler = Handler(Looper.getMainLooper())
    private val retryJobs = HashMap<String, Runnable>()
    private val retryDelayMs = 5000L

    // Penerima chat: aktif otomatis selama aplikasi terbuka
    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var listening = false

    @Volatile
    private var listenError: String? = null

    @Volatile
    private var listenerGen = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.statusBarColor = Color.parseColor("#06301F")
        window.navigationBarColor = Color.parseColor("#051C14")

        bindViews()

        rvMessages.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        rvMessages.adapter = ChatAdapter(mutableListOf())

        convAdapter = ConversationsAdapter { openChat(it.ip) }
        rvChats.layoutManager = LinearLayoutManager(this)
        rvChats.adapter = convAdapter

        contactsAdapter = ContactsAdapter { onContactClicked(it) }
        rvContacts.layoutManager = LinearLayoutManager(this)
        rvContacts.adapter = contactsAdapter

        buildSettings()
        setupClicks()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentPage == PAGE_LIST) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                } else {
                    showPage(PAGE_LIST)
                }
            }
        })

        startListening()
        refreshLocalIp()
        refreshProfile()
        refreshChats()
        showPage(PAGE_LIST)

        if (Prefs.getUsername(this).isBlank()) askName(null)
    }

    private fun bindViews() {
        pageList = findViewById(R.id.pageList)
        pageChat = findViewById(R.id.pageChat)
        pageContacts = findViewById(R.id.pageContacts)
        pageSettings = findViewById(R.id.pageSettings)

        navChat = findViewById(R.id.navChat)
        navContacts = findViewById(R.id.navContacts)
        navSettings = findViewById(R.id.navSettings)
        navChatIcon = findViewById(R.id.navChatIcon)
        navContactsIcon = findViewById(R.id.navContactsIcon)
        navSettingsIcon = findViewById(R.id.navSettingsIcon)
        navChatText = findViewById(R.id.navChatText)
        navContactsText = findViewById(R.id.navContactsText)
        navSettingsText = findViewById(R.id.navSettingsText)

        tvLocalIp = findViewById(R.id.tvLocalIp)
        tvListenState = findViewById(R.id.tvListenState)
        etSearch = findViewById(R.id.etSearch)
        rvChats = findViewById(R.id.rvChats)
        tvListEmpty = findViewById(R.id.tvListEmpty)

        tvChatTitle = findViewById(R.id.tvChatTitle)
        tvChatStatus = findViewById(R.id.tvChatStatus)
        rvMessages = findViewById(R.id.rvMessages)
        etMessage = findViewById(R.id.etMessage)

        rvContacts = findViewById(R.id.rvContacts)
        tvContactsEmpty = findViewById(R.id.tvContactsEmpty)

        tvProfileAvatar = findViewById(R.id.tvProfileAvatar)
        tvProfileName = findViewById(R.id.tvProfileName)
        tvProfileSub = findViewById(R.id.tvProfileSub)
    }

    private fun setupClicks() {
        navChat.setOnClickListener { showPage(PAGE_LIST) }
        navContacts.setOnClickListener { showPage(PAGE_CONTACTS) }
        navSettings.setOnClickListener { showPage(PAGE_SETTINGS) }

        // Daftar chat
        findViewById<View>(R.id.btnAddRoom).setOnClickListener { showJoinDialog() }
        findViewById<View>(R.id.btnListMenu).setOnClickListener { v ->
            val menu = PopupMenu(this, v)
            menu.menu.add(0, 1, 0, "Mulai chat baru")
            menu.menu.add(0, 2, 1, "Hapus semua riwayat chat")
            menu.setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> showJoinDialog()
                    2 -> clearAllHistory()
                }
                true
            }
            menu.show()
        }
        findViewById<View>(R.id.cardIp).setOnClickListener {
            if (!listening || serverSocket == null) {
                startListening()
                toast("Mencoba menyiapkan penerimaan chat...")
            }
            val ip = getLocalIpAddress()
            if (ip == null) {
                toast("IP belum terdeteksi. Aktifkan Wi-Fi atau hotspot.")
            } else {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("IP", ip))
                toast("IP $ip disalin")
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                refreshChats()
            }
        })

        // Chat pribadi
        findViewById<View>(R.id.btnChatBack).setOnClickListener { showPage(PAGE_LIST) }
        findViewById<View>(R.id.btnChatMenu).setOnClickListener { v -> showChatMenu(v) }
        findViewById<View>(R.id.btnSend).setOnClickListener {
            val msg = etMessage.text.toString().trim()
            if (msg.isNotEmpty() && sendMessage(msg)) etMessage.setText("")
        }

        // Kontak
        findViewById<View>(R.id.btnContactsRefresh).setOnClickListener { checkContacts() }
        findViewById<View>(R.id.btnContactsAdd).setOnClickListener { showAddContactDialog() }

        // Profil
        findViewById<View>(R.id.cardProfile).setOnClickListener { askName(null) }
    }

    // ---------- Navigasi ----------
    private fun showPage(p: Int) {
        currentPage = p
        if (p != PAGE_CHAT) openIp = null
        pageList.visibility = if (p == PAGE_LIST) View.VISIBLE else View.GONE
        pageChat.visibility = if (p == PAGE_CHAT) View.VISIBLE else View.GONE
        pageContacts.visibility = if (p == PAGE_CONTACTS) View.VISIBLE else View.GONE
        pageSettings.visibility = if (p == PAGE_SETTINGS) View.VISIBLE else View.GONE

        if (p != PAGE_CHAT) hideKeyboard()
        when (p) {
            PAGE_LIST -> {
                refreshLocalIp()
                refreshChats()
            }
            PAGE_CONTACTS -> {
                refreshContacts()
                checkContacts()
            }
            PAGE_SETTINGS -> {
                refreshLocalIp()
                refreshProfile()
            }
        }
        updateNav()
    }

    private fun updateNav() {
        val active = if (currentPage == PAGE_CHAT) PAGE_LIST else currentPage
        styleNav(navChat, navChatIcon, navChatText, active == PAGE_LIST)
        styleNav(navContacts, navContactsIcon, navContactsText, active == PAGE_CONTACTS)
        styleNav(navSettings, navSettingsIcon, navSettingsText, active == PAGE_SETTINGS)
    }

    private fun styleNav(container: View, icon: ImageView, text: TextView, active: Boolean) {
        val color = Color.parseColor(if (active) COLOR_ACTIVE else COLOR_INACTIVE)
        icon.imageTintList = ColorStateList.valueOf(color)
        text.setTextColor(color)
        if (active) container.setBackgroundResource(R.drawable.bg_nav_active)
        else container.setBackgroundColor(Color.TRANSPARENT)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(pageChat.windowToken, 0)
    }

    // ---------- Tampilan daftar & status ----------
    private fun refreshLocalIp() {
        val localIp = getLocalIpAddress() ?: "Tidak terdeteksi (aktifkan Wi-Fi/Hotspot)"
        tvLocalIp.text = "IP HP ini: $localIp • Port $port"
        tvProfileSub.text = "IP HP ini: $localIp • ketuk untuk ubah nama"
        tvListenState.text = when {
            serverSocket != null -> "Siap menerima chat. Teman tinggal Gabung ke IP ini. Ketuk untuk menyalin."
            listenError != null -> "Tidak bisa menerima chat: $listenError. Ketuk untuk mencoba lagi."
            else -> "Menyiapkan penerimaan chat..."
        }
    }

    private fun refreshProfile() {
        val name = Prefs.getUsername(this)
        tvProfileName.text = if (name.isBlank()) "Belum ada nama" else name
        tvProfileAvatar.text = if (name.isBlank()) "?" else name.trim().take(1).uppercase(Locale.ROOT)
    }

    /** Daftar chat: satu baris per teman yang punya riwayat atau sedang tersambung. */
    private fun refreshChats() {
        val q = etSearch.text.toString().trim().lowercase(Locale.ROOT)
        val list = convs.values
            .filter { it.messages.isNotEmpty() || it.conn != null || it.connecting }
            .filter {
                q.isEmpty() ||
                    it.name.lowercase(Locale.ROOT).contains(q) ||
                    it.ip.contains(q) ||
                    it.lastPreview.lowercase(Locale.ROOT).contains(q)
            }
            .sortedByDescending { it.lastActive }
        convAdapter.submit(list)
        tvListEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        rvChats.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun refreshChatHeader(c: Conversation) {
        if (openIp != c.ip) return
        tvChatTitle.text = c.name.ifBlank { c.ip }
        val (text, color) = when {
            c.connecting -> "Menghubungkan..." to "#E9C46A"
            c.conn != null -> "Online • ${c.ip}" to COLOR_ACTIVE
            c.outbox.isNotEmpty() -> "Teman belum online • pesan akan terkirim otomatis" to "#E9C46A"
            else -> "Offline • ketuk ⋮ lalu Sambung ulang" to "#F28B82"
        }
        tvChatStatus.text = text
        tvChatStatus.setTextColor(Color.parseColor(color))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun dead(): Boolean = isFinishing || isDestroyed

    // ---------- Nama ----------
    private fun currentName(): String =
        Prefs.getUsername(this).replace("|", "").replace(Regex("\\s+"), " ").trim().ifEmpty { "Saya" }

    private fun savedName(ip: String): String =
        Prefs.getHosts(this).firstOrNull { it.ip == ip }?.name ?: ""

    private fun ensureName(then: () -> Unit) {
        if (Prefs.getUsername(this).isBlank()) askName(then) else then()
    }

    private fun askName(then: (() -> Unit)?) {
        val input = EditText(this).apply {
            hint = "Nama panggilan"
            setText(Prefs.getUsername(this@MainActivity))
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Nama kamu")
            .setMessage("Nama ini tampil di chat dan dikenali teman.")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val n = input.text.toString().replace("|", "").replace(Regex("\\s+"), " ").trim()
                if (n.isEmpty()) {
                    toast("Nama tidak boleh kosong")
                } else {
                    Prefs.setUsername(this, n)
                    refreshProfile()
                    then?.invoke()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    // ---------- Mulai chat ----------
    private fun showJoinDialog() {
        val input = EditText(this).apply {
            hint = "IP teman, cth: 10.83.2.185"
            setText(Prefs.getLastIp(this@MainActivity))
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Mulai chat")
            .setMessage("Masukkan IP HP teman. Teman tidak perlu menekan apa pun, cukup aplikasi LAN Chat-nya terbuka.")
            .setView(input)
            .setPositiveButton("Mulai") { _, _ ->
                val ip = input.text.toString().trim()
                if (ip.isEmpty()) toast("Masukkan IP teman terlebih dahulu") else ensureName { startChat(ip) }
            }
            .setNeutralButton("Dari kontak") { _, _ -> showPage(PAGE_CONTACTS) }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Buka chat dengan IP ini. Kalau belum tersambung, sambungkan otomatis. */
    private fun startChat(ip: String) {
        if (ip == getLocalIpAddress()) {
            toast("Itu IP HP ini sendiri")
            return
        }
        Prefs.setLastIp(this, ip)
        val c = convs.getOrPut(ip) { Conversation(ip, savedName(ip)) }
        openChat(ip)
        connectNow(c)
    }

    /** Sambung ke teman (background), lalu kirim pesan yang tertahan. */
    private fun connectNow(c: Conversation) {
        if (c.conn != null || c.connecting) return
        c.connecting = true
        refreshChatHeader(c)
        val myName = currentName()
        thread(start = true) {
            try {
                val d = dialPeer(c.ip, myName)
                runOnUiThread {
                    if (dead()) {
                        closeQuietly(d.conn.socket)
                        return@runOnUiThread
                    }
                    if (d.peerName.isNotBlank()) c.name = d.peerName
                    Prefs.addHost(this, c.ip, d.peerName)
                    attach(c, d.conn)
                    addSystem(c, "Terhubung dengan ${c.name}.")
                }
                readLoop(c.ip, d.conn, d.reader)
            } catch (e: Exception) {
                runOnUiThread {
                    if (dead()) return@runOnUiThread
                    c.connecting = false
                    // Saat ada pesan tertahan, coba lagi diam-diam; kalau tidak, beri tahu
                    if (c.outbox.isNotEmpty()) {
                        scheduleRetry(c)
                    } else {
                        addSystem(c, "Tidak bisa terhubung ke ${c.ip}. Pastikan aplikasi LAN Chat terbuka di HP itu dan Wi-Fi-nya sama.")
                    }
                    refreshChatHeader(c)
                    refreshChats()
                }
            }
        }
    }

    /** Sambungan + jabat tangan. Dipanggil dari background thread, melempar exception bila gagal. */
    private fun dialPeer(ip: String, myName: String): Dialed {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(ip, port), 5000)
            socket.keepAlive = true
            val w = PrintWriter(socket.getOutputStream(), true)
            val r = BufferedReader(InputStreamReader(socket.getInputStream()))
            socket.soTimeout = 4000
            w.println("$HELLO|$myName")
            val reply = try {
                r.readLine()
            } catch (e: SocketTimeoutException) {
                null
            }
            if (reply == null || !reply.startsWith(WELCOME)) {
                throw IllegalStateException("aplikasi di $ip tidak menjawab")
            }
            socket.soTimeout = 0
            return Dialed(Conn(socket, w), reply.substringAfter('|', ""), r)
        } catch (e: Exception) {
            closeQuietly(socket)
            throw e
        }
    }

    /** Coba sambung lagi tiap beberapa detik selama aplikasi terbuka, selama masih ada pesan tertahan. */
    private fun scheduleRetry(c: Conversation) {
        if (retryJobs.containsKey(c.ip)) return
        val job = Runnable {
            retryJobs.remove(c.ip)
            if (dead()) return@Runnable
            if (c.outbox.isEmpty()) return@Runnable
            if (c.conn == null) connectNow(c) else flushOutbox(c)
        }
        retryJobs[c.ip] = job
        handler.postDelayed(job, retryDelayMs)
    }

    /** Kirim semua pesan tertahan, urut. Pesan yang gagal dikembalikan ke antrean. */
    private fun flushOutbox(c: Conversation) {
        val conn = c.conn ?: return
        if (c.outbox.isEmpty()) return
        val items = c.outbox.toList()
        c.outbox.clear()
        thread(start = true) {
            val sent = mutableListOf<ChatMessage>()
            var failed = false
            for (m in items) {
                try {
                    conn.writer.println("${m.sender}|${encode(m.text)}")
                    if (conn.writer.checkError()) {
                        failed = true
                        break
                    }
                    sent.add(m)
                } catch (e: Exception) {
                    failed = true
                    break
                }
            }
            runOnUiThread {
                if (dead()) return@runOnUiThread
                for (m in sent) m.pending = false
                if (failed) {
                    val unsent = items.filter { m -> sent.none { it === m } }
                    val rest = c.outbox.toList()
                    c.outbox.clear()
                    c.outbox.addAll(unsent)
                    c.outbox.addAll(rest)
                    dropConn(c, conn, "Terputus dari ${c.name.ifBlank { c.ip }}.")
                }
                if (openIp == c.ip) rvMessages.adapter?.notifyDataSetChanged()
                refreshChats()
            }
            if (failed) closeQuietly(conn.socket)
        }
    }

    /** Sambungan baru ke sebuah chat. Sambungan lama ke teman yang sama ditutup. Pesan tertahan langsung dikirim. */
    private fun attach(c: Conversation, conn: Conn) {
        val old = c.conn
        c.conn = conn
        c.connecting = false
        if (old != null && old !== conn) thread(start = true) { closeQuietly(old.socket) }
        refreshChatHeader(c)
        refreshChats()
        flushOutbox(c)
    }

    /** Teman yang menyambung ke HP ini: chat-nya dibuat/dilanjutkan otomatis. */
    private fun handleIncoming(client: Socket) {
        thread(start = true) {
            try {
                client.keepAlive = true
                val w = PrintWriter(client.getOutputStream(), true)
                val r = BufferedReader(InputStreamReader(client.getInputStream()))
                client.soTimeout = 5000

                val first = r.readLine()
                if (first == null) {
                    closeQuietly(client)
                    return@thread
                }
                // Cek status dari tab Kontak: jawab tanpa membuat chat
                if (first.startsWith(PING)) {
                    w.println("$PONG|${currentName()}")
                    closeQuietly(client)
                    return@thread
                }
                if (!first.startsWith(HELLO)) {
                    closeQuietly(client)
                    return@thread
                }

                val peerName = first.substringAfter('|', "")
                w.println("$WELCOME|${currentName()}")
                client.soTimeout = 0

                val ip = client.inetAddress?.hostAddress
                if (ip == null) {
                    closeQuietly(client)
                    return@thread
                }
                val conn = Conn(client, w)

                runOnUiThread {
                    if (dead()) {
                        closeQuietly(client)
                        return@runOnUiThread
                    }
                    val c = convs.getOrPut(ip) { Conversation(ip, peerName.ifBlank { savedName(ip) }) }
                    if (peerName.isNotBlank()) c.name = peerName
                    Prefs.addHost(this, ip, c.name)
                    attach(c, conn)
                    addSystem(c, "${c.name} terhubung.")
                    if (currentPage == PAGE_LIST) {
                        openChat(ip)
                    } else if (openIp != ip) {
                        toast("${c.name} mengajak chat")
                    }
                }
                readLoop(ip, conn, r)
            } catch (e: Exception) {
                closeQuietly(client)
            }
        }
    }

    /** Membaca pesan dari satu teman. Hanya masuk ke chat teman itu. */
    private fun readLoop(ip: String, conn: Conn, reader: BufferedReader) {
        try {
            while (true) {
                val raw = reader.readLine() ?: break
                if (raw.startsWith("\u0001")) continue

                val parts = raw.split("|", limit = 2)
                val sender = if (parts.size == 2 && parts[0].isNotBlank()) parts[0] else "Teman"
                val content = decode(if (parts.size == 2) parts[1] else raw)
                runOnUiThread {
                    if (dead()) return@runOnUiThread
                    val c = convs[ip] ?: return@runOnUiThread
                    addMessage(c, sender, content, false)
                }
            }
        } catch (e: Exception) {
            // koneksi terputus
        } finally {
            closeQuietly(conn.socket)
            runOnUiThread {
                if (dead()) return@runOnUiThread
                val c = convs[ip] ?: return@runOnUiThread
                dropConn(c, conn, "Terputus dari ${c.name.ifBlank { ip }}.")
            }
        }
    }

    private fun dropConn(c: Conversation, conn: Conn, reason: String) {
        if (c.conn === conn) {
            c.conn = null
            addSystem(c, reason)
        }
        if (c.outbox.isNotEmpty()) scheduleRetry(c)
        refreshChatHeader(c)
        refreshChats()
    }

    // ---------- Chat terbuka ----------
    private fun openChat(ip: String) {
        val c = convs[ip] ?: return
        c.unread = 0
        openIp = ip
        tvChatTitle.text = c.name.ifBlank { c.ip }
        rvMessages.adapter = ChatAdapter(c.messages)
        showPage(PAGE_CHAT)
        refreshChatHeader(c)
        if (c.messages.isNotEmpty()) rvMessages.scrollToPosition(c.messages.size - 1)
        refreshChats()
    }

    private fun showChatMenu(anchor: View) {
        val ip = openIp ?: return
        val c = convs[ip] ?: return
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Sambung ulang")
        menu.menu.add(0, 2, 1, "Putuskan koneksi")
        menu.menu.add(0, 3, 2, "Hapus riwayat chat ini")
        menu.menu.add(0, 4, 3, "Salin IP teman")
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> if (c.conn == null) connectNow(c) else toast("Sudah terhubung")
                2 -> disconnect(c)
                3 -> {
                    c.messages.clear()
                    c.lastPreview = ""
                    c.lastTime = ""
                    rvMessages.adapter?.notifyDataSetChanged()
                    refreshChats()
                    toast("Riwayat chat dihapus")
                }
                4 -> {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("IP", ip))
                    toast("IP $ip disalin")
                }
            }
            true
        }
        menu.show()
    }

    private fun disconnect(c: Conversation) {
        val conn = c.conn
        if (conn == null) {
            toast("Sudah tidak terhubung")
            return
        }
        c.conn = null
        addSystem(c, "Kamu memutuskan koneksi.")
        refreshChatHeader(c)
        thread(start = true) { closeQuietly(conn.socket) }
    }

    private fun clearAllHistory() {
        for (c in convs.values) {
            c.messages.clear()
            c.lastPreview = ""
            c.lastTime = ""
            c.unread = 0
        }
        rvMessages.adapter?.notifyDataSetChanged()
        refreshChats()
        toast("Semua riwayat chat dihapus")
    }

    /** Tutup semua sambungan tanpa pesan. Dipakai juga saat aplikasi ditutup. */
    private fun dropAllConns() {
        val live = convs.values.mapNotNull { c ->
            val conn = c.conn
            c.conn = null
            conn
        }
        thread(start = true) { live.forEach { closeQuietly(it.socket) } }
        for (c in convs.values) refreshChatHeader(c)
        refreshChats()
    }

    private fun disconnectAll() {
        dropAllConns()
        toast("Semua koneksi diputus")
    }

    private fun sendMessage(text: String): Boolean {
        val ip = openIp ?: return false
        val c = convs[ip] ?: return false
        val myName = currentName()
        val online = c.conn != null && c.outbox.isEmpty()
        val m = addMessage(c, myName, text, true, pending = !online)
        c.outbox.add(m)
        if (c.conn != null) flushOutbox(c) else connectNow(c)
        return true
    }

    private fun addMessage(
        c: Conversation,
        sender: String,
        text: String,
        isMine: Boolean,
        pending: Boolean = false
    ): ChatMessage {
        val time = nowHm()
        val m = ChatMessage(sender, text, time, isMine, pending)
        c.messages.add(m)
        val preview = if (isMine) "Kamu: $text" else text
        c.lastPreview = preview.replace("\n", " ")
        c.lastTime = time
        c.lastActive = System.currentTimeMillis()

        if (openIp == c.ip) {
            val idx = c.messages.size - 1
            rvMessages.adapter?.notifyItemInserted(idx)
            rvMessages.scrollToPosition(idx)
        } else if (!isMine && sender != "Sistem") {
            c.unread++
        }
        if (!isMine && sender != "Sistem") alertIncoming()
        refreshChats()
        return m
    }

    private fun addSystem(c: Conversation, text: String) {
        addMessage(c, "Sistem", text, false)
    }

    // ---------- Kontak ----------
    private fun refreshContacts() {
        val hosts = Prefs.getHosts(this)
        contactsAdapter.submit(hosts)
        tvContactsEmpty.visibility = if (hosts.isEmpty()) View.VISIBLE else View.GONE
        rvContacts.visibility = if (hosts.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun onContactClicked(h: SavedHost) {
        val title = if (h.name.isNotBlank()) "${h.name} (${h.ip})" else h.ip
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setItems(arrayOf("Mulai chat", "Ubah nama", "Salin IP", "Hapus kontak")) { _, i ->
                when (i) {
                    0 -> ensureName { startChat(h.ip) }
                    1 -> showEditContactName(h)
                    2 -> {
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("IP", h.ip))
                        toast("IP ${h.ip} disalin")
                    }
                    3 -> MaterialAlertDialogBuilder(this)
                        .setTitle("Hapus kontak?")
                        .setMessage(title)
                        .setPositiveButton("Hapus") { _, _ ->
                            Prefs.removeHost(this, h.ip)
                            refreshContacts()
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                }
            }
            .show()
    }

    private fun showEditContactName(h: SavedHost) {
        val input = EditText(this).apply {
            hint = "Nama kontak"
            setText(h.name)
            setSingleLine(true)
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Ubah nama")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isEmpty()) {
                    toast("Nama tidak boleh kosong")
                } else {
                    Prefs.addHost(this, h.ip, n)
                    convs[h.ip]?.name = n
                    refreshContacts()
                    refreshChats()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun showAddContactDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        val etName = EditText(this).apply {
            hint = "Nama (opsional)"
            setSingleLine(true)
        }
        val etIp = EditText(this).apply {
            hint = "IP teman, cth: 10.83.2.185"
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        box.addView(etName)
        box.addView(etIp)
        MaterialAlertDialogBuilder(this)
            .setTitle("Tambah kontak")
            .setView(box)
            .setPositiveButton("Simpan") { _, _ ->
                val ip = etIp.text.toString().trim()
                if (ip.isEmpty()) {
                    toast("IP tidak boleh kosong")
                } else {
                    Prefs.addHost(this, ip, etName.text.toString())
                    refreshContacts()
                    checkContacts()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Cek apakah tiap kontak sedang terbuka aplikasinya (butuh jawaban asli). */
    private fun checkContacts() {
        val hosts = Prefs.getHosts(this)
        for (h in hosts) {
            contactsAdapter.setStatus(h.ip, ContactsAdapter.ST_CHECKING)
            thread(start = true) {
                var st = ContactsAdapter.ST_OFFLINE
                var name = ""
                try {
                    val s = Socket()
                    s.connect(InetSocketAddress(h.ip, port), 1500)
                    s.soTimeout = 1500
                    val w = PrintWriter(s.getOutputStream(), true)
                    w.println(PING)
                    val r = BufferedReader(InputStreamReader(s.getInputStream()))
                    val reply = r.readLine()
                    if (reply != null && reply.startsWith(PONG)) {
                        st = ContactsAdapter.ST_ONLINE
                        name = reply.substringAfter('|', "")
                    }
                    closeQuietly(s)
                } catch (e: Exception) {
                    // tidak terjangkau
                }
                runOnUiThread {
                    if (dead()) return@runOnUiThread
                    if (name.isNotBlank() && h.name.isBlank()) {
                        Prefs.addHost(this, h.ip, name)
                        refreshContacts()
                    }
                    contactsAdapter.setStatus(h.ip, st)
                }
            }
        }
    }

    // ---------- Pengaturan ----------
    private fun addRow(container: LinearLayout, icon: Int, title: String, value: String, onClick: () -> Unit) {
        if (container.childCount > 0) {
            val divider = View(this)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            lp.marginStart = dp(54)
            divider.layoutParams = lp
            divider.setBackgroundColor(Color.parseColor("#12402E"))
            container.addView(divider)
        }
        val row = layoutInflater.inflate(R.layout.item_setting_row, container, false)
        row.findViewById<ImageView>(R.id.ivRowIcon).setImageResource(icon)
        row.findViewById<TextView>(R.id.tvRowTitle).text = title
        row.findViewById<TextView>(R.id.tvRowValue).text = value
        row.setOnClickListener { onClick() }
        container.addView(row)
    }

    private fun buildSettings() {
        val main = findViewById<LinearLayout>(R.id.llSettingsMain)
        addRow(main, R.drawable.ic_bell, "Notifikasi & Suara", "") { showNotifDialog() }
        addRow(main, R.drawable.ic_chat, "Chat", "") { showChatSettings() }
        addRow(main, R.drawable.ic_contrast, "Tema", "Hijau Gelap") { toast("Saat ini hanya tema Hijau Gelap") }
        addRow(main, R.drawable.ic_globe, "Bahasa", "Indonesia") { toast("Saat ini hanya Bahasa Indonesia") }

        val info = findViewById<LinearLayout>(R.id.llSettingsInfo)
        addRow(info, R.drawable.ic_help, "Bantuan", "") { Info.showHelp(this) }
        addRow(info, R.drawable.ic_lock, "Kebijakan Privasi", "") { Info.showPrivacy(this) }
        addRow(info, R.drawable.ic_info, "Tentang Aplikasi", "") { Info.showAbout(this) }
        addRow(info, R.drawable.ic_download, "Pembaruan APK", "") { Info.showUpdate(this) }
        addRow(info, R.drawable.ic_settings, "Versi APK", "v${Info.versionName(this)}") { Info.showVersion(this) }
    }

    private fun showNotifDialog() {
        val checked = booleanArrayOf(Prefs.getSound(this), Prefs.getVibrate(this))
        MaterialAlertDialogBuilder(this)
            .setTitle("Notifikasi & Suara")
            .setMultiChoiceItems(arrayOf("Bunyi saat pesan masuk", "Getar saat pesan masuk"), checked) { _, which, isChecked ->
                if (which == 0) Prefs.setSound(this, isChecked) else Prefs.setVibrate(this, isChecked)
            }
            .setPositiveButton("Selesai", null)
            .show()
    }

    private fun showChatSettings() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Chat")
            .setItems(arrayOf("Hapus semua riwayat chat", "Putuskan semua koneksi")) { _, i ->
                when (i) {
                    0 -> clearAllHistory()
                    1 -> disconnectAll()
                }
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun alertIncoming() {
        if (Prefs.getSound(this)) {
            try {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                RingtoneManager.getRingtone(applicationContext, uri)?.play()
            } catch (e: Exception) {
                // abaikan
            }
        }
        if (Prefs.getVibrate(this)) vibrateShort()
    }

    @Suppress("DEPRECATION")
    private fun vibrateShort() {
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            if (!v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                v.vibrate(80)
            }
        } catch (e: Exception) {
            // abaikan
        }
    }

    // ---------- Menerima chat (aktif otomatis selama aplikasi terbuka) ----------
    private fun startListening() {
        if (listening) return
        listening = true
        listenError = null
        val gen = ++listenerGen

        thread(start = true) {
            val server: ServerSocket
            try {
                server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
            } catch (e: Exception) {
                listening = false
                listenError = e.message ?: "error"
                runOnUiThread { if (!dead()) refreshLocalIp() }
                return@thread
            }
            serverSocket = server
            runOnUiThread { if (!dead()) refreshLocalIp() }

            try {
                while (gen == listenerGen) {
                    val client = server.accept()
                    handleIncoming(client)
                }
            } catch (e: Exception) {
                // server ditutup
            } finally {
                if (gen == listenerGen) {
                    listening = false
                    serverSocket = null
                }
            }
        }
    }

    private fun stopListening() {
        listenerGen++
        listening = false
        val s = serverSocket
        serverSocket = null
        thread(start = true) {
            try { s?.close() } catch (e: Exception) { }
        }
    }

    // ---------- Pesan ----------
    // "|" dipakai sebagai pemisah nama dan pesan
    // Pesan multi-baris dikirim 1 baris: \n -> \\n, backslash di-escape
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

    override fun onResume() {
        super.onResume()
        startListening()
        refreshLocalIp()
    }

    override fun onDestroy() {
        super.onDestroy()
        for (job in retryJobs.values) handler.removeCallbacks(job)
        retryJobs.clear()
        dropAllConns()
        stopListening()
    }
}
