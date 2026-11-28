package com.example.lanchat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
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
    private lateinit var etSearch: EditText
    private lateinit var rowRoom: View
    private lateinit var tvRoomTitle: TextView
    private lateinit var tvRoomPreview: TextView
    private lateinit var tvRoomTime: TextView
    private lateinit var tvRoomBadge: TextView
    private lateinit var tvListEmpty: TextView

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

    private val messages = mutableListOf<ChatMessage>()
    private lateinit var adapter: ChatAdapter

    // Status room
    private var roomActive = false
    private var roomTitle = ""
    private var statusBadge = "Offline"
    private var statusDetail = "Belum terhubung"
    private var lastPreview = ""
    private var lastTime = ""
    private var unread = 0

    private class Conn(val socket: Socket, val writer: PrintWriter)

    // Host: banyak teman bisa gabung. Join: hanya 1 koneksi (ke host).
    private val conns = CopyOnWriteArrayList<Conn>()

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var isHost = false

    // Nama yang dipakai di thread jaringan (diisi dari UI thread)
    @Volatile
    private var localName = "Saya"

    // Penanda generasi koneksi: thread lama tidak boleh mengubah UI koneksi baru
    @Volatile
    private var connectionId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.statusBarColor = Color.parseColor("#06301F")
        window.navigationBarColor = Color.parseColor("#051C14")

        bindViews()

        adapter = ChatAdapter(messages)
        rvMessages.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        rvMessages.adapter = adapter

        contactsAdapter = ContactsAdapter { onContactClicked(it) }
        rvContacts.layoutManager = LinearLayoutManager(this)
        rvContacts.adapter = contactsAdapter

        localName = currentName()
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

        refreshLocalIp()
        refreshProfile()
        refreshRoomRow()
        showPage(PAGE_LIST)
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
        etSearch = findViewById(R.id.etSearch)
        rowRoom = findViewById(R.id.rowRoom)
        tvRoomTitle = findViewById(R.id.tvRoomTitle)
        tvRoomPreview = findViewById(R.id.tvRoomPreview)
        tvRoomTime = findViewById(R.id.tvRoomTime)
        tvRoomBadge = findViewById(R.id.tvRoomBadge)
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
        findViewById<View>(R.id.btnAddRoom).setOnClickListener { v ->
            val menu = PopupMenu(this, v)
            menu.menu.add(0, 1, 0, "Buat Room (Host)")
            menu.menu.add(0, 2, 1, "Gabung Room")
            menu.setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> ensureName { hostRoom() }
                    2 -> showJoinDialog()
                }
                true
            }
            menu.show()
        }
        findViewById<View>(R.id.btnListMenu).setOnClickListener { v -> showRoomMenu(v) }
        findViewById<View>(R.id.btnChatMenu).setOnClickListener { v -> showRoomMenu(v) }
        findViewById<View>(R.id.btnChatBack).setOnClickListener { showPage(PAGE_LIST) }

        findViewById<View>(R.id.cardIp).setOnClickListener {
            val ip = getLocalIpAddress()
            if (ip == null) {
                toast("IP belum terdeteksi. Aktifkan Wi-Fi atau hotspot.")
            } else {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("IP", ip))
                toast("IP $ip disalin")
            }
        }
        rowRoom.setOnClickListener { showPage(PAGE_CHAT) }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                refreshRoomRow()
            }
        })

        // Chat
        findViewById<View>(R.id.btnSend).setOnClickListener {
            val msg = etMessage.text.toString().trim()
            if (msg.isNotEmpty()) {
                if (sendMessage(msg)) etMessage.setText("")
            }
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
        pageList.visibility = if (p == PAGE_LIST) View.VISIBLE else View.GONE
        pageChat.visibility = if (p == PAGE_CHAT) View.VISIBLE else View.GONE
        pageContacts.visibility = if (p == PAGE_CONTACTS) View.VISIBLE else View.GONE
        pageSettings.visibility = if (p == PAGE_SETTINGS) View.VISIBLE else View.GONE

        if (p != PAGE_CHAT) hideKeyboard()
        when (p) {
            PAGE_LIST -> refreshLocalIp()
            PAGE_CHAT -> {
                unread = 0
                if (messages.isNotEmpty()) rvMessages.scrollToPosition(messages.size - 1)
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
        refreshRoomRow()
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

    private fun showRoomMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Putuskan koneksi")
        menu.menu.add(0, 2, 1, "Hapus riwayat chat")
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> disconnectRoom()
                2 -> {
                    clearMessages()
                    toast("Riwayat chat dihapus")
                }
            }
            true
        }
        menu.show()
    }

    // ---------- Tampilan status ----------
    private fun refreshLocalIp() {
        val localIp = getLocalIpAddress() ?: "Tidak terdeteksi (aktifkan Wi-Fi/Hotspot)"
        tvLocalIp.text = "IP HP ini: $localIp • Port $port"
        tvProfileSub.text = "IP HP ini: $localIp • ketuk untuk ubah nama"
    }

    private fun refreshProfile() {
        val name = Prefs.getUsername(this)
        tvProfileName.text = if (name.isBlank()) "Belum ada nama" else name
        tvProfileAvatar.text = if (name.isBlank()) "?" else name.trim().take(1).uppercase(Locale.ROOT)
    }

    private fun refreshRoomRow() {
        val q = etSearch.text.toString().trim().lowercase(Locale.ROOT)
        val matches = q.isEmpty() ||
            roomTitle.lowercase(Locale.ROOT).contains(q) ||
            lastPreview.lowercase(Locale.ROOT).contains(q)
        rowRoom.visibility = if (roomActive && matches) View.VISIBLE else View.GONE
        tvListEmpty.visibility = if (roomActive) View.GONE else View.VISIBLE

        tvRoomTitle.text = roomTitle
        tvRoomPreview.text = if (lastPreview.isNotEmpty()) lastPreview else statusDetail
        tvRoomTime.text = lastTime
        if (unread > 0) {
            tvRoomBadge.text = if (unread > 99) "99+" else unread.toString()
            tvRoomBadge.visibility = View.VISIBLE
        } else {
            tvRoomBadge.visibility = View.INVISIBLE
        }

        tvChatTitle.text = if (roomTitle.isEmpty()) "Room" else roomTitle
        tvChatStatus.text = statusDetail
        val color = when (statusBadge) {
            "Online" -> COLOR_ACTIVE
            "Menunggu", "Menghubungkan" -> "#E9C46A"
            else -> "#F28B82"
        }
        tvChatStatus.setTextColor(Color.parseColor(color))
    }

    private fun updateStatus(badge: String, detail: String) {
        statusBadge = badge
        statusDetail = detail
        refreshRoomRow()
    }

    private fun clearMessages() {
        messages.clear()
        adapter.notifyDataSetChanged()
        unread = 0
        lastPreview = ""
        lastTime = ""
        refreshRoomRow()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ---------- Alur Host / Join ----------
    private fun currentName(): String =
        Prefs.getUsername(this).replace("|", "").replace(Regex("\\s+"), " ").trim().ifEmpty { "Saya" }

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
                    localName = n
                    refreshProfile()
                    then?.invoke()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun hostRoom() {
        refreshLocalIp()
        startHostServer()
        showPage(PAGE_CHAT)
    }

    private fun joinRoom(ip: String) {
        Prefs.setLastIp(this, ip)
        connectToHost(ip)
        showPage(PAGE_CHAT)
    }

    private fun showJoinDialog() {
        val input = EditText(this).apply {
            hint = "IP Host, cth: 10.83.2.185"
            setText(Prefs.getLastIp(this@MainActivity))
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Gabung Room")
            .setMessage("Masukkan IP HP yang sudah menekan Buat Room (Host).")
            .setView(input)
            .setPositiveButton("Gabung") { _, _ ->
                val ip = input.text.toString().trim()
                if (ip.isEmpty()) toast("Masukkan IP Host terlebih dahulu") else ensureName { joinRoom(ip) }
            }
            .setNeutralButton("Dari kontak") { _, _ -> showPage(PAGE_CONTACTS) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun disconnectRoom() {
        closeConnections()
        roomActive = false
        roomTitle = ""
        statusBadge = "Offline"
        statusDetail = "Belum terhubung"
        clearMessages()
        showPage(PAGE_LIST)
        toast("Koneksi diputus")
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
            .setItems(arrayOf("Gabung ke room ini", "Ubah nama", "Salin IP", "Hapus kontak")) { _, i ->
                when (i) {
                    0 -> ensureName { joinRoom(h.ip) }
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
                    else -> {}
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
                if (n.isEmpty()) toast("Nama tidak boleh kosong") else {
                    Prefs.addHost(this, h.ip, n)
                    refreshContacts()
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
            hint = "IP Host, cth: 10.83.2.185"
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

    /** Cek apakah tiap kontak sedang menjadi Host (butuh jawaban asli dari aplikasinya). */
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
                    s.close()
                } catch (e: Exception) {
                    // tidak terjangkau
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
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
            .setItems(arrayOf("Hapus riwayat chat", "Putuskan koneksi")) { _, i ->
                when (i) {
                    0 -> {
                        clearMessages()
                        toast("Riwayat chat dihapus")
                    }
                    1 -> if (roomActive) disconnectRoom() else toast("Belum terhubung")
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

    // ---------- Host ----------
    private fun startHostServer() {
        closeConnections()
        val id = connectionId
        isHost = true
        localName = currentName()
        roomActive = true
        roomTitle = "Room saya (Host)"
        clearMessages()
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
                    client.keepAlive = true
                    val conn = Conn(client, PrintWriter(client.getOutputStream(), true))
                    val reader = BufferedReader(InputStreamReader(client.getInputStream()))
                    thread(start = true) { listenToConn(conn, reader, "Teman", id) }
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
        val myName = currentName()
        localName = myName
        roomActive = true
        roomTitle = "Room $hostIp"
        clearMessages()
        updateStatus("Menghubungkan", "Menyambungkan ke $hostIp:$port...")

        thread(start = true) {
            try {
                val socket = Socket()
                socket.connect(InetSocketAddress(hostIp, port), 5000)
                socket.keepAlive = true
                val conn = Conn(socket, PrintWriter(socket.getOutputStream(), true))
                val reader = BufferedReader(InputStreamReader(socket.getInputStream()))

                // Jabat tangan: tunggu jawaban asli dari aplikasi Host (maks 4 detik)
                socket.soTimeout = 4000
                conn.writer.println("$HELLO|$myName")
                val reply = try {
                    reader.readLine()
                } catch (e: java.net.SocketTimeoutException) {
                    null
                }
                if (reply == null || !reply.startsWith(WELCOME)) {
                    try { socket.close() } catch (e: Exception) { }
                    ui(id) {
                        updateStatus(
                            "Gagal",
                            "Jaringan terhubung ke $hostIp tapi aplikasi Host tidak menjawab. " +
                                "Pastikan Host sudah menekan Buat Room (Host), memakai APK terbaru, dan IP-nya benar."
                        )
                    }
                    return@thread
                }
                socket.soTimeout = 0
                val hostName = reply.substringAfter('|', "")

                if (id != connectionId) {
                    socket.close()
                    return@thread
                }
                conns.add(conn)
                // Simpan IP Host (beserta namanya) ke Kontak
                Prefs.addHost(this, hostIp, hostName)
                Prefs.setLastIp(this, hostIp)
                ui(id) {
                    val label = if (hostName.isNotBlank()) "$hostName ($hostIp)" else hostIp
                    roomTitle = "Room ${hostName.ifBlank { hostIp }}"
                    updateStatus("Online", "Terhubung ke Host $hostIp:$port")
                    addMessage("Sistem", "Berhasil masuk ke room $label.", false)
                }
                listenToConn(conn, reader, "Host", id)
            } catch (e: Exception) {
                ui(id) {
                    updateStatus("Gagal", "Tidak bisa terhubung: ${e.message ?: "cek IP & Wi-Fi sama"}")
                }
            }
        }
    }

    private fun registerClient(conn: Conn, id: Int, name: String) {
        conns.add(conn)
        val ip = conn.socket.inetAddress?.hostAddress ?: "?"
        val label = if (name.isNotBlank()) "$name ($ip)" else ip
        ui(id) {
            updateStatus("Online", "${conns.size} perangkat terhubung")
            addMessage("Sistem", "$label bergabung ke room.", false)
        }
    }

    private fun listenToConn(conn: Conn, reader: BufferedReader, fallbackName: String, id: Int) {
        // Di sisi Host, teman baru dianggap bergabung setelah mengirim HELLO
        var registered = !isHost
        try {
            while (true) {
                val raw = reader.readLine() ?: break

                // Cek status dari tab Kontak: jawab tanpa mendaftarkan sebagai teman
                if (raw.startsWith(PING)) {
                    conn.writer.println("$PONG|$localName")
                    continue
                }
                if (raw.startsWith(HELLO)) {
                    conn.writer.println("$WELCOME|$localName")
                    if (!registered) {
                        registered = true
                        registerClient(conn, id, raw.substringAfter('|', ""))
                    }
                    continue
                }
                if (raw.startsWith(WELCOME)) continue
                if (!registered) {
                    // klien versi lama tanpa HELLO
                    registered = true
                    registerClient(conn, id, "")
                }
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
            // Sambungan sekadar cek status (belum jadi teman) tidak mengubah tampilan
            if (registered || !isHost) {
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
    }

    // ---------- Kirim ----------
    private fun sendMessage(message: String): Boolean {
        if (conns.isEmpty()) {
            updateStatus("Offline", "Belum terhubung ke perangkat lain!")
            return false
        }

        // "|" dipakai sebagai pemisah nama dan pesan
        val myName = currentName()
        localName = myName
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

        lastPreview = if (isMine) "Kamu: $text" else if (sender == "Sistem") text else "$sender: $text"
        lastPreview = lastPreview.replace("\n", " ")
        lastTime = time
        if (!isMine && sender != "Sistem") {
            if (currentPage != PAGE_CHAT) unread++
            alertIncoming()
        }
        refreshRoomRow()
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

    override fun onResume() {
        super.onResume()
        refreshLocalIp()
    }

    override fun onDestroy() {
        super.onDestroy()
        closeConnections()
    }
}
