package com.example.lanchat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Info pembaruan dari version.json. */
data class UpdateInfo(val versionCode: Long, val versionName: String, val apkUrl: String)

/**
 * Cek, unduh, dan pasang pembaruan APK.
 * Pemasangan tetap lewat pemasang sistem, jadi pengguna cukup menekan "Pasang".
 */
object Updater {
    private const val APK_NAME = "lanchat-update.apk"

    /**
     * Tautan version.json bawaan. Workflow GitHub mengganti teks ini dengan
     * alamat repo tempat build dibuat, jadi pengguna tidak perlu mengisi apa pun.
     */
    const val DEFAULT_URL = "UPDATE_URL_PLACEHOLDER"

    /** Ambil version.json. Panggilan jaringan, jadi harus dari thread latar belakang. */
    fun fetchInfo(url: String): UpdateInfo {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 10000
        conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode != 200) throw IllegalStateException("server menjawab ${conn.responseCode}")
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val o = JSONObject(text)
            return UpdateInfo(
                o.getLong("versionCode"),
                o.optString("versionName"),
                o.getString("apkUrl")
            )
        } finally {
            conn.disconnect()
        }
    }

    fun apkFile(ctx: Context): File =
        File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, APK_NAME)

    /**
     * Unduh APK di thread latar belakang.
     * onProgress dan onDone selalu dipanggil di thread utama.
     */
    fun download(
        ctx: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit,
        onDone: (Boolean, String) -> Unit
    ) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            var ok = false
            var err = ""
            try {
                val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 30000
                conn.instanceFollowRedirects = true
                try {
                    if (conn.responseCode != 200) throw IllegalStateException("server menjawab ${conn.responseCode}")
                    val total = conn.contentLength.toLong()
                    val out = apkFile(ctx)
                    if (out.exists()) out.delete()
                    var read = 0L
                    var lastPct = -2
                    conn.inputStream.use { inp ->
                        out.outputStream().use { o ->
                            val buf = ByteArray(16384)
                            while (true) {
                                val n = inp.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n)
                                read += n
                                val pct = if (total > 0) (read * 100 / total).toInt() else -1
                                if (pct != lastPct) {
                                    lastPct = pct
                                    main.post { onProgress(pct) }
                                }
                            }
                        }
                    }
                    ok = true
                } finally {
                    conn.disconnect()
                }
            } catch (e: Exception) {
                err = e.message ?: "gagal mengunduh"
            }
            main.post { onDone(ok, err) }
        }.start()
    }

    /**
     * Buka pemasang sistem.
     * Kalau izin "pasang aplikasi dari sumber ini" belum diberikan, buka pengaturannya dulu.
     * Return false berarti izin itu belum ada dan pengguna perlu mengulang setelah mengaktifkannya.
     */
    fun install(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            val i = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${ctx.packageName}")
            )
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile(ctx))
        val i = Intent(Intent.ACTION_VIEW)
        i.setDataAndType(uri, "application/vnd.android.package-archive")
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(i)
        return true
    }
}
