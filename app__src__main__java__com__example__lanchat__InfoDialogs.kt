package com.example.lanchat

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Dialog informasi untuk menu Pengaturan. */
object Info {

    private val main = Handler(Looper.getMainLooper())
    private const val CHECK_EVERY_MS = 6L * 60 * 60 * 1000
    private const val PREFS = "lanchat_prefs"
    private const val KEY_LAST_CHECK = "last_update_check"

    fun versionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    @Suppress("DEPRECATION")
    fun versionCode(ctx: Context): Long = try {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (e: Exception) {
        0L
    }

    private fun showText(ctx: Context, title: String, message: String) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Tutup", null)
            .show()
    }

    fun showPrivacy(ctx: Context) = showText(
        ctx, "Kebijakan Privasi",
        "LAN Chat menghormati privasi Anda.\n\n" +
            "Data yang disimpan di HP ini:\n" +
            "• Nama panggilan yang Anda isi.\n" +
            "• Daftar kontak (alamat IP teman dan namanya).\n" +
            "• Riwayat chat, disimpan di penyimpanan internal aplikasi dalam keadaan terenkripsi. Kuncinya tersimpan di Android Keystore, jadi file riwayat tidak bisa dibaca di luar aplikasi.\n" +
            "• Pengaturan bunyi/getar.\n" +
            "Data ini hanya ada di HP Anda dan tidak dikirim ke server mana pun. Riwayat tetap ada walaupun aplikasi ditutup atau di-swipe dari recent apps. Menghapus data aplikasi atau mencopot aplikasi akan menghapusnya.\n\n" +
            "Pesan chat:\n" +
            "• Dikirim langsung antar HP lewat Wi-Fi atau hotspot yang sama, tanpa server dan tanpa internet.\n" +
            "• Terenkripsi antar kedua HP (ECDH P-256 dan AES-256-GCM). Kunci sesi dibuat baru setiap kali tersambung dan tidak pernah dikirim lewat jaringan.\n" +
            "• Untuk memastikan tidak ada orang lain yang menyadap, cocokkan kode verifikasi di menu ⋮ chat dengan kode di HP teman.\n" +
            "• Pesan yang belum terkirim ditahan di HP ini dan dikirim otomatis saat teman kembali online.\n\n" +
            "Internet hanya dipakai untuk memeriksa dan mengunduh pembaruan dari GitHub. Chat tidak memakai internet.\n\n" +
            "Izin yang dipakai: Internet, status jaringan, status Wi-Fi, getar, notifikasi, layanan latar belakang, jalan otomatis setelah HP dinyalakan, dan pasang aplikasi (untuk pembaruan).\n\n" +
            "Aplikasi tidak memakai iklan, pelacak, analitik, kamera, mikrofon, lokasi, atau kontak telepon."
    )

    fun showAbout(ctx: Context) = showText(
        ctx, "Tentang Aplikasi",
        "LAN Chat v${versionName(ctx)}\n\n" +
            "Aplikasi chat lokal antar HP lewat Wi-Fi atau hotspot yang sama, tanpa kuota internet.\n\n" +
            "Cara kerja:\n" +
            "• Layanan LAN Chat berjalan di latar belakang dengan notifikasi permanen \"LAN Chat aktif\". Setelah HP dinyalakan ulang, layanan ini jalan lagi sendiri.\n" +
            "• Teman cukup memulai chat ke IP HP Anda. Di HP teman muncul notifikasi, dan chat otomatis tersimpan di daftarnya.\n" +
            "• Setiap teman punya chat pribadi sendiri, seperti WhatsApp. Chat satu orang tidak terlihat oleh yang lain.\n" +
            "• Tanda baca: ⏳ menunggu, ✓ terkirim, ✓✓ diterima, ✓✓ biru dibaca.\n" +
            "• IP teman yang pernah terhubung tersimpan di tab Kontak.\n" +
            "• Semua HP harus berada di jaringan yang sama."
    )

    fun showHelp(ctx: Context) = showText(
        ctx, "Bantuan",
        "Cara memulai chat:\n" +
            "1. Pasang dan buka aplikasi sekali di kedua HP. Izinkan notifikasi saat diminta.\n" +
            "2. Lihat IP HP teman di tab Chat (kartu IP HP ini).\n" +
            "3. Di HP kamu, tekan + lalu isi IP teman (atau pilih dari tab Kontak) dan tekan Mulai.\n" +
            "4. Chat langsung terbuka. Teman mendapat notifikasi, dan chat-nya muncul otomatis.\n\n" +
            "Agar HP teman tetap bisa menerima chat walaupun aplikasi tidak dibuka (Xiaomi/HyperOS/MIUI):\n" +
            "• Buka Pengaturan > Aplikasi > LAN Chat > Autostart, lalu aktifkan.\n" +
            "• Buka Penghemat baterai > Tanpa batasan (No restrictions) untuk LAN Chat.\n" +
            "• Jangan tekan \"Paksa berhenti\". Itu mematikan layanan sampai aplikasi dibuka lagi.\n\n" +
            "Kalau gagal tersambung:\n" +
            "• Pastikan kedua HP di Wi-Fi yang sama. Tiga angka pertama IP biasanya sama.\n" +
            "• Layanan LAN Chat harus berjalan di HP teman (notifikasi \"LAN Chat aktif\" terlihat).\n" +
            "• Jangan mulai chat ke IP HP sendiri.\n" +
            "• Kalau muncul \"Port 8080 dipakai\", tekan Paksa berhenti di LAN Chat lalu buka lagi.\n" +
            "• Beberapa Wi-Fi memblokir komunikasi antar-HP (AP isolation). Coba hotspot dari salah satu HP.\n" +
            "• IP bisa berubah saat Wi-Fi tersambung ulang. Kalau berubah, perbarui kontaknya.\n\n" +
            "Catatan: pesan hanya sampai bila layanan di HP teman berjalan. Grup belum didukung, chat hanya satu lawan satu."
    )

    fun showVersion(ctx: Context) = showText(
        ctx, "Versi APK",
        "Versi aplikasi: ${versionName(ctx)}\n" +
            "Nomor build: ${versionCode(ctx)}\n" +
            "Nama paket: ${ctx.packageName}\n\n" +
            "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
            "Perangkat: ${Build.MANUFACTURER} ${Build.MODEL}"
    )

    private fun updateUrl(ctx: Context): String =
        Prefs.getUpdateUrl(ctx).ifEmpty { Updater.DEFAULT_URL }

    /** Menu Pembaruan: cek sekarang. Kalau ada versi baru, tampilkan pop-up Unduh & pasang. */
    fun showUpdate(ctx: Context) {
        Toast.makeText(ctx, "Memeriksa pembaruan...", Toast.LENGTH_SHORT).show()
        checkUpdate(ctx, manual = true)
    }

    /**
     * Dipanggil saat aplikasi dibuka. Hanya memeriksa kalau sudah 6 jam sejak pemeriksaan terakhir,
     * dan diam saja kalau tidak ada internet atau tidak ada pembaruan.
     */
    fun autoCheckUpdate(ctx: Context) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_CHECK, 0L) < CHECK_EVERY_MS) return
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
        checkUpdate(ctx, manual = false)
    }

    private fun checkUpdate(ctx: Context, manual: Boolean) {
        val url = updateUrl(ctx)
        Thread {
            try {
                val info = Updater.fetchInfo(url)
                main.post {
                    if (info.versionCode > versionCode(ctx)) {
                        offerUpdate(ctx, info)
                    } else if (manual) {
                        Toast.makeText(ctx, "Sudah versi terbaru (v${versionName(ctx)})", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                if (manual) {
                    main.post {
                        Toast.makeText(
                            ctx,
                            "Gagal memeriksa pembaruan: ${e.message ?: "tidak ada internet"}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }.start()
    }

    private fun offerUpdate(ctx: Context, info: UpdateInfo) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Pembaruan tersedia")
            .setMessage(
                "Versi baru: v${info.versionName} (build ${info.versionCode})\n" +
                    "Versi kamu: v${versionName(ctx)} (build ${versionCode(ctx)})\n\n" +
                    "Tekan Unduh & pasang. Setelah unduhan selesai, tekan Pasang di layar sistem. Nama, kontak, dan riwayat chat tetap ada."
            )
            .setPositiveButton("Unduh & pasang") { _, _ -> downloadUpdate(ctx, info) }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun downloadUpdate(ctx: Context, info: UpdateInfo) {
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle("Mengunduh pembaruan")
            .setMessage("0%")
            .setCancelable(false)
            .show()
        Updater.download(
            ctx, info,
            onProgress = { pct -> dialog.setMessage(if (pct < 0) "Mengunduh..." else "$pct%") },
            onDone = { ok, err ->
                dialog.dismiss()
                if (!ok) {
                    Toast.makeText(ctx, "Unduhan gagal: $err", Toast.LENGTH_LONG).show()
                } else if (!Updater.install(ctx)) {
                    Toast.makeText(
                        ctx,
                        "Izinkan \"Pasang aplikasi\" untuk LAN Chat, lalu ketuk Unduh & pasang lagi.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        )
    }
}
