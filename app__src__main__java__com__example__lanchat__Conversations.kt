package com.example.lanchat

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.io.PrintWriter
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.SecretKey

// Pesan kontrol (tidak pernah ditampilkan sebagai chat)
internal const val HELLO = "\u0001HELLO"
internal const val WELCOME = "\u0001WELCOME"
internal const val PING = "\u0001PING"
internal const val PONG = "\u0001PONG"

internal fun closeQuietly(s: Socket) {
    try { s.close() } catch (e: Exception) { }
}

internal fun nowHm(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

/** Satu sambungan ke satu teman, sudah dengan kunci sesi terenkripsi. */
class Conn(val socket: Socket, val writer: PrintWriter, val key: SecretKey, val code: String)

/**
 * Satu pesan.
 * status (hanya untuk pesan saya): 0 menunggu, 1 terkirim, 2 diterima teman, 3 sudah dibaca.
 * readSent (hanya pesan masuk): sudah saya beri tahu bahwa sudah dibaca.
 */
data class ChatMessage(
    val id: String,
    val sender: String,
    val text: String,
    val time: String,
    val isMine: Boolean,
    var status: Int = 0,
    var readSent: Boolean = false
)

/** Satu chat pribadi dengan satu teman, dikenali dari IP-nya. */
class Conversation(var ip: String, var name: String) {
    /** ID permanen teman (kosong bila belum pernah terhubung dengan versi baru). */
    var deviceId = ""
    val messages = mutableListOf<ChatMessage>()

    @Volatile
    var conn: Conn? = null

    @Volatile
    var connecting = false

    var unread = 0
    var lastPreview = ""
    var lastTime = ""
    var lastActive = 0L
}

class ConversationsAdapter(private val onClick: (Conversation) -> Unit) :
    RecyclerView.Adapter<ConversationsAdapter.VH>() {

    private var items: List<Conversation> = emptyList()

    fun submit(list: List<Conversation>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val avatar: TextView = v.findViewById(R.id.tvConvAvatar)
        val name: TextView = v.findViewById(R.id.tvConvName)
        val preview: TextView = v.findViewById(R.id.tvConvPreview)
        val time: TextView = v.findViewById(R.id.tvConvTime)
        val badge: TextView = v.findViewById(R.id.tvConvBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_conversation, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val c = items[position]
        val title = c.name.ifBlank { c.ip }
        h.name.text = title
        h.avatar.text = title.trim().take(1).uppercase(Locale.ROOT)
        h.preview.text = c.lastPreview.ifEmpty {
            if (c.conn != null) "Online" else "Belum ada pesan"
        }
        h.time.text = c.lastTime
        if (c.unread > 0) {
            h.badge.visibility = View.VISIBLE
            h.badge.text = if (c.unread > 99) "99+" else c.unread.toString()
        } else {
            h.badge.visibility = View.GONE
        }
        h.itemView.setOnClickListener { onClick(c) }
    }
}
