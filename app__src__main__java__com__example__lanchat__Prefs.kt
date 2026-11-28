package com.example.lanchat

import android.content.Context

data class SavedHost(val ip: String, val name: String)

/** Penyimpanan lokal (hanya di HP ini): nama, IP terakhir, daftar IP tersimpan, tautan pembaruan. */
object Prefs {
    private const val FILE = "lanchat_prefs"

    private fun sp(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun getUsername(c: Context): String = sp(c).getString("username", "") ?: ""
    fun setUsername(c: Context, v: String) {
        sp(c).edit().putString("username", v).apply()
    }

    fun getLastIp(c: Context): String = sp(c).getString("last_ip", "") ?: ""
    fun setLastIp(c: Context, v: String) {
        sp(c).edit().putString("last_ip", v).apply()
    }

    fun getUpdateUrl(c: Context): String = sp(c).getString("update_url", "") ?: ""
    fun setUpdateUrl(c: Context, v: String) {
        sp(c).edit().putString("update_url", v).apply()
    }

    fun getSound(c: Context): Boolean = sp(c).getBoolean("notif_sound", true)
    fun setSound(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("notif_sound", v).apply()
    }

    fun getVibrate(c: Context): Boolean = sp(c).getBoolean("notif_vibrate", true)
    fun setVibrate(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("notif_vibrate", v).apply()
    }

    fun getHosts(c: Context): MutableList<SavedHost> {
        val raw = sp(c).getString("hosts", "") ?: ""
        val result = mutableListOf<SavedHost>()
        for (line in raw.split("\n")) {
            if (line.isBlank()) continue
            val p = line.split("\t", limit = 2)
            if (p[0].isBlank()) continue
            result.add(SavedHost(p[0], p.getOrElse(1) { "" }))
        }
        return result
    }

    private fun putHosts(c: Context, list: List<SavedHost>) {
        val raw = list.joinToString("\n") { "${it.ip}\t${it.name}" }
        sp(c).edit().putString("hosts", raw).apply()
    }

    /** Simpan IP; yang terbaru ditaruh paling atas. Nama lama dipertahankan bila nama baru kosong. */
    fun addHost(c: Context, ip: String, name: String) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return
        val cleanName = name.replace(Regex("\\s+"), " ").trim()
        val list = getHosts(c)
        val old = list.firstOrNull { it.ip == cleanIp }
        list.removeAll { it.ip == cleanIp }
        list.add(0, SavedHost(cleanIp, if (cleanName.isNotEmpty()) cleanName else (old?.name ?: "")))
        putHosts(c, list.take(20))
    }

    fun removeHost(c: Context, ip: String) {
        val list = getHosts(c)
        list.removeAll { it.ip == ip }
        putHosts(c, list)
    }

    fun clearHosts(c: Context) {
        putHosts(c, emptyList())
    }
}
