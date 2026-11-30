package com.example.lanchat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Locale
import kotlin.concurrent.thread

private const val PAGE_LIST = 0
private const val PAGE_CHAT = 1
private const val PAGE_CONTACTS = 2
private const val PAGE_SETTINGS = 3

private const val COLOR_ACTIVE = "#1ED47F"
private const val COLOR_INACTIVE = "#8FB3A1"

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
            SentHolder(inflater.inflate(R.layout.item_message_sent, parent, false))
        } else {
            ReceivedHolder(inflater.inflate(R.layout.item_message_received, parent, false))
        }
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val msg = items[position]
        if (holder is SentHolder) {
            holder.tvText.text = msg.text
            // Tanda baca: menunggu, terkirim, diterima, dibaca
            val (mark, color) = when (msg.status) {
                0 -> " • Menunggu" to "#CCFBF1"
                1 -> " ✓" to "#CCFBF1"
                2 -> " ✓✓" to "#CCFBF1"
                else -> " ✓✓ Dibaca" to "#7DD3FC"
            }
            holder.tvTime.text = msg.time + mark
            holder.tvTime.setTextColor(Color.parseColor(color))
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

    private val port = ChatEngine.PORT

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

    // Daftar chat
    private lateinit var tvLocalIp: TextView
    private lateinit var tvListenState: TextView
    private lateinit var etSearch: EditText
    private lateinit var rvChats: RecyclerView
    private lateinit var tvListEmpty: TextView
    private lateinit var convAdapter: ConversationsAdapter

    // Chat pribadi
    private lateinit var tvChatTitle: TextView
    private lateinit var tvChatStatus: TextView
    private lateinit var rvMessages: RecyclerView
    private lateinit var etMessage: EditText
    private var boundIp: String? = null
    private var shownCount = 0

    // Kontak
    private lateinit var rvContacts: RecyclerView
    private lateinit var tvContactsEmpty: TextView
    private lateinit var contactsAdapter: ContactsAdapter

    // Profil
    private lateinit var tvProfileAvatar: TextView
    private lateinit var tvProfileName: TextView
    private lateinit var tvProfileSub: TextView

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.statusBarColor = Color.parseColor("#06301F")
        window.navigationBarColor = Color.parseColor("#051C14")

        ChatEngine.init(this)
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

        // Layanan latar belakang: menjaga penerimaan chat walaupun layar ditutup
        ContextCompat.startForegroundService(this, Intent(this, ChatService::class.java))
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        refreshLocalIp()
        refreshProfile()
        refreshChats()
        showPage(PAGE_LIST)
        handleIntent(intent)

        if (Prefs.getUsername(this).isBlank()) askName(null)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        ChatEngine.uiVisible = true
        ChatEngine.onChanged = { refreshAll() }
        ChatEngine.onNewChat = { ip -> onRemoteChat(ip) }
        ChatEngine.startListening()
        refreshLocalIp()
        refreshAll()
        Info.autoCheckUpdate(this)
    }

    override fun onPause() {
        super.onPause()
        ChatEngine.uiVisible = false
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            ChatEngine.onChanged = null
            ChatEngine.onNewChat = null
        }
    }

    private fun handleIntent(i: Intent?) {
        val ip = i?.getStringExtra("open_ip") ?: return
        i.removeExtra("open_ip")
        if (ChatEngine.convs.containsKey(ip)) openChat(ip)
    }

    /** Teman baru menyambung: buka chat-nya kalau sedang di daftar, kalau tidak beri tahu saja. */
    private fun onRemoteChat(ip: String) {
        val c = ChatEngine.convs[ip] ?: return
        if (currentPage == PAGE_LIST) {
            openChat(ip)
        } else if (ChatEngine.openIp != ip) {
            toast("${c.name} mengajak chat")
        }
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

        findViewById<View>(R.id.btnAddRoom).setOnClickListener { showJoinDialog() }
        findViewById<View>(R.id.btnListMenu).setOnClickListener { v ->
            val menu = PopupMenu(this, v)
            menu.menu.add(0, 1, 0, "Mulai chat baru")
            menu.menu.add(0, 2, 1, "Hapus semua riwayat chat")
            menu.setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> showJoinDialog()
                    2 -> confirmClearAll()
                }
                true
            }
            menu.show()
        }
        findViewById<View>(R.id.cardIp).setOnClickListener {
            if (!ChatEngine.listening) {
                ChatEngine.startListening()
                toast("Mencoba menyiapkan penerimaan chat...")
            }
            val ip = ChatEngine.localIp()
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

        findViewById<View>(R.id.btnChatBack).setOnClickListener { showPage(PAGE_LIST) }
        findViewById<View>(R.id.btnChatMenu).setOnClickListener { v -> showChatMenu(v) }
        findViewById<View>(R.id.btnSend).setOnClickListener {
            val msg = etMessage.text.toString().trim()
            val ip = ChatEngine.openIp
            if (msg.isNotEmpty() && ip != null && ChatEngine.sendText(ip, msg)) {
                etMessage.setText("")
            }
        }

        findViewById<View>(R.id.btnContactsRefresh).setOnClickListener { checkContacts() }
        findViewById<View>(R.id.btnContactsAdd).setOnClickListener { showAddContactDialog() }

        findViewById<View>(R.id.cardProfile).setOnClickListener { askName(null) }
    }

    // ---------- Navigasi ----------
    private fun showPage(p: Int) {
        currentPage = p
        if (p != PAGE_CHAT) ChatEngine.openIp = null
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

    // ---------- Tampilan ----------
    /** Dipanggil mesin setiap ada perubahan. */
    private fun refreshAll() {
        if (isDestroyed) return
        refreshChats()
        if (currentPage == PAGE_LIST) refreshLocalIp()
        val ip = ChatEngine.openIp
        val c = ip?.let { ChatEngine.convs[it] }
        if (currentPage == PAGE_CHAT && c != null) {
            refreshChatHeader(c)
            if (boundIp != c.ip) {
                openChatBinding(c)
            } else {
                rvMessages.adapter?.notifyDataSetChanged()
                if (c.messages.size > shownCount) rvMessages.scrollToPosition(c.messages.size - 1)
                shownCount = c.messages.size
            }
        }
    }

    private fun refreshLocalIp() {
        val localIp = ChatEngine.localIp() ?: "Tidak terdeteksi (aktifkan Wi-Fi/Hotspot)"
        tvLocalIp.text = "IP HP ini: $localIp • Port $port"
        tvProfileSub.text = "IP HP ini: $localIp • ketuk untuk ubah nama"
        tvListenState.text = when {
            ChatEngine.isServing() -> "Siap menerima chat, bahkan saat aplikasi ditutup. Teman tinggal Gabung ke IP ini."
            ChatEngine.listenError != null -> "Tidak bisa menerima chat: ${ChatEngine.listenError}. Ketuk untuk mencoba lagi."
            else -> "Menyiapkan penerimaan chat..."
        }
    }

    private fun refreshProfile() {
        val name = Prefs.getUsername(this)
        tvProfileName.text = if (name.isBlank()) "Belum ada nama" else name
        tvProfileAvatar.text = if (name.isBlank()) "?" else name.trim().take(1).uppercase(Locale.ROOT)
    }

    private fun refreshChats() {
        val q = etSearch.text.toString().trim().lowercase(Locale.ROOT)
        val list = ChatEngine.convs.values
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
        tvChatTitle.text = c.name.ifBlank { c.ip }
        val (text, color) = when {
            c.connecting -> "Menghubungkan..." to "#E9C46A"
            c.conn != null -> "Online • ${c.ip}" to COLOR_ACTIVE
            c.messages.any { it.isMine && it.status < 2 } -> "Teman belum online • pesan menunggu" to "#E9C46A"
            else -> "Offline • ketuk ⋮ lalu Sambung ulang" to "#F28B82"
        }
        tvChatStatus.text = text
        tvChatStatus.setTextColor(Color.parseColor(color))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ---------- Nama ----------
    private fun currentName(): String = ChatEngine.myName()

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

    // ---------- Chat ----------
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
            .setMessage("Masukkan IP HP teman. Teman tidak perlu menekan apa pun, cukup aplikasi LAN Chat-nya terpasang.")
            .setView(input)
            .setPositiveButton("Mulai") { _, _ ->
                val ip = input.text.toString().trim()
                if (ip.isEmpty()) {
                    toast("Masukkan IP teman terlebih dahulu")
                } else if (ip == ChatEngine.localIp()) {
                    toast("Itu IP HP ini sendiri")
                } else {
                    Prefs.setLastIp(this, ip)
                    ensureName {
                        ChatEngine.startChat(ip)
                        openChat(ip)
                    }
                }
            }
            .setNeutralButton("Dari kontak") { _, _ -> showPage(PAGE_CONTACTS) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun openChat(ip: String) {
        val c = ChatEngine.convs[ip] ?: return
        ChatEngine.openIp = ip
        showPage(PAGE_CHAT)
        openChatBinding(c)
        ChatEngine.markChatRead(ip)
        refreshChatHeader(c)
    }

    private fun openChatBinding(c: Conversation) {
        boundIp = c.ip
        rvMessages.adapter = ChatAdapter(c.messages)
        shownCount = c.messages.size
        if (c.messages.isNotEmpty()) rvMessages.scrollToPosition(c.messages.size - 1)
        refreshChatHeader(c)
    }

    private fun showChatMenu(anchor: View) {
        val ip = ChatEngine.openIp ?: return
        val c = ChatEngine.convs[ip] ?: return
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Sambung ulang")
        menu.menu.add(0, 2, 1, "Putuskan koneksi")
        menu.menu.add(0, 3, 2, "Kode verifikasi")
        menu.menu.add(0, 4, 3, "Hapus riwayat chat ini")
        menu.menu.add(0, 5, 4, "Salin IP teman")
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> if (c.conn == null) ChatEngine.connectNow(c) else toast("Sudah terhubung")
                2 -> if (c.conn != null) ChatEngine.disconnect(c) else toast("Sudah tidak terhubung")
                3 -> showVerifyCode(c)
                4 -> ChatEngine.clearHistory(c)
                5 -> {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("IP", ip))
                    toast("IP $ip disalin")
                }
            }
            true
        }
        menu.show()
    }

    private fun showVerifyCode(c: Conversation) {
        val conn = c.conn
        val msg = if (conn == null) {
            "Kode muncul saat chat tersambung. Sambungkan dulu, lalu buka menu ini lagi."
        } else {
            "Kode verifikasi chat ini:\n\n${conn.code}\n\n" +
                "Minta teman membuka menu yang sama di HP-nya dan cocokkan kodenya. " +
                "Kalau sama, berarti tidak ada orang lain yang menyadap chat ini."
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Kode verifikasi")
            .setMessage(msg)
            .setPositiveButton("Tutup", null)
            .show()
    }

    private fun confirmClearAll() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Hapus semua riwayat chat?")
            .setMessage("Semua pesan di HP ini akan dihapus. Kontak tetap tersimpan.")
            .setPositiveButton("Hapus") { _, _ -> ChatEngine.clearAllHistory() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun hideKeyboardIfNeeded() = hideKeyboard()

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
                    0 -> ensureName {
                        ChatEngine.startChat(h.ip)
                        openChat(h.ip)
                    }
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
                    ChatEngine.convs[h.ip]?.name = n
                    refreshContacts()
                    refreshAll()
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

    /** Cek apakah tiap kontak sedang terpasang dan terbuka aplikasinya (butuh jawaban asli). */
    private fun checkContacts(allowScan: Boolean = true) {
        val hosts = Prefs.getHosts(this)
        if (hosts.isEmpty()) return
        val pending = java.util.concurrent.atomic.AtomicInteger(hosts.size)
        val anyOffline = java.util.concurrent.atomic.AtomicBoolean(false)
        for (h in hosts) {
            contactsAdapter.setStatus(h.ip, ContactsAdapter.ST_CHECKING)
            thread(start = true) {
                var st = ContactsAdapter.ST_OFFLINE
                var name = ""
                var id = ""
                try {
                    val f = Discovery.probe(h.ip, 1500, 1500)
                    if (f != null) {
                        name = f.name
                        id = f.id
                        // IP ini sekarang dipakai HP lain: bukan teman ini
                        val sameDevice = h.deviceId.isBlank() || id.isBlank() || h.deviceId == id
                        if (sameDevice) st = ContactsAdapter.ST_ONLINE
                    }
                } catch (e: Exception) {
                    // tidak terjangkau
                }
                if (st != ContactsAdapter.ST_ONLINE) anyOffline.set(true)
                val last = pending.decrementAndGet() == 0
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    if (st == ContactsAdapter.ST_ONLINE) {
                        // Simpan nama dan Device ID supaya IP baru bisa dilacak nanti
                        if ((name.isNotBlank() && h.name.isBlank()) || (id.isNotBlank() && h.deviceId.isBlank())) {
                            Prefs.addHost(this, h.ip, name, id)
                            ChatEngine.convs[h.ip]?.let { c -> if (id.isNotBlank()) c.deviceId = id }
                            refreshContacts()
                        }
                    }
                    contactsAdapter.setStatus(h.ip, st)
                    if (last && allowScan && anyOffline.get()) {
                        // Ada yang offline: mungkin IP-nya berganti. Cari di jaringan lalu cek lagi.
                        toast("Mencari teman yang IP-nya berganti…")
                        Discovery.requestScan(force = true) {
                            if (!isDestroyed) {
                                refreshContacts()
                                checkContacts(allowScan = false)
                            }
                        }
                    }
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
                    0 -> confirmClearAll()
                    1 -> {
                        ChatEngine.disconnectAll()
                        toast("Semua koneksi diputus")
                    }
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
}
