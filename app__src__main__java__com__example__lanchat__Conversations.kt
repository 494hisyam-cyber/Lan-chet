package com.example.lanchat

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.io.PrintWriter
import java.net.Socket
import java.util.Locale

/** Satu sambungan TCP ke satu teman. */
class Conn(val socket: Socket, val writer: PrintWriter)

/**
 * Satu chat pribadi dengan satu teman (identitasnya IP).
 * Pesan hanya dikirim ke teman ini, jadi chat lain tidak ikut terlihat.
 */
class Conversation(val ip: String, var name: String) {
    val messages = mutableListOf<ChatMessage>()

    @Volatile
    var conn: Conn? = null

    @Volatile
    var connecting = false

    // Pesan yang belum terkirim (teman sedang offline). Dikirim otomatis saat tersambung lagi.
    val outbox = ArrayDeque<ChatMessage>()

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
