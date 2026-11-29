package com.example.lanchat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.EditText
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Dialog informasi untuk menu Pengaturan. */
object Info {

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
            "• Pengaturan bunyi/getar dan tautan unduhan pembaruan (jika diisi).\n" +
            "Data ini hanya ada di HP Anda dan tidak dikirim ke server mana pun. Riwayat tetap ada walaupun aplikasi ditutup atau di-swipe dari recent apps. Menghapus data aplikasi atau mencopot aplikasi akan menghapusnya.\n\n" +
            "Pesan chat:\n" +
            "• Dikirim langsung antar HP lewat Wi-Fi atau hotspot yang sama, tanpa server dan tanpa internet.\n" +
            "• Terenkripsi end-to-end antar kedua HP (ECDH P-256 dan AES-256-GCM). Kunci sesi dibuat baru setiap kali tersambung dan tidak pernah dikirim lewat jaringan.\n" +
            "• Untuk memastikan tidak ada orang lain yang menyadap, cocokkan kode verifikasi di menu ⋮ chat dengan kode di HP teman.\n" +
            "• Pesan yang belum terkirim ditahan di HP ini dan dikirim otomatis saat teman kembali online.\n\n" +
            "Izin yang dipakai: Internet, status jaringan, status Wi-Fi (untuk terhubung ke perangkat lain di jaringan lokal), getar, dan notifikasi (untuk memberi tahu pesan masuk).\n\n" +
            "Aplikasi tidak memakai iklan, pelacak, analitik, kamera, mikrofon, lokasi, atau kontak telepon."
    )

    fun showAbout(ctx: Context) = showText(
        ctx, "Tentang Aplikasi",
        "LAN Chat v${versionName(ctx)}\n\n" +
            "Aplikasi chat lokal antar HP lewat Wi-Fi atau hotspot yang sama, tanpa kuota internet.\n\n" +
            "Cara kerja:\n" +
            "• Layanan LAN Chat berjalan di latar belakang dengan notifikasi permanen \"LAN Chat aktif\", jadi HP tetap bisa menerima chat walaupun aplikasi ditutup.\n" +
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
            "Agar pesan tetap masuk saat aplikasi ditutup (Xiaomi/HyperOS/MIUI):\n" +
            "• Buka Pengaturan > Aplikasi > LAN Chat > Autostart, lalu aktifkan.\n" +
            "• Buka Penghemat baterai > Tanpa batasan (No restrictions) untuk LAN Chat.\n" +
            "• Jangan tekan \"Paksa berhenti\" kalau ingin tetap menerima pesan.\n\n" +
            "Kalau gagal tersambung:\n" +
            "• Pastikan kedua HP di Wi-Fi yang sama. Tiga angka pertama IP biasanya sama.\n" +
            "• Layanan LAN Chat harus berjalan di HP teman (notifikasi \"LAN Chat aktif\" terlihat).\n" +
            "• Jangan mulai chat ke IP HP sendiri.\n" +
            "• Kalau muncul \"Port 8080 dipakai\", tekan Paksa berhenti di LAN Chat lalu buka lagi.\n" +
            "• Pasang APK versi yang sama di semua HP.\n" +
            "• Beberapa Wi-Fi memblokir komunikasi antar-HP. Coba hotspot dari salah satu HP.\n" +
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

    fun showUpdate(ctx: Context) {
        val saved = Prefs.getUpdateUrl(ctx)
        val msg = "Versi terpasang: v${versionName(ctx)} (build ${versionCode(ctx)})\n\n" +
            "Aplikasi ini berjalan tanpa internet, jadi tidak memeriksa pembaruan otomatis.\n\n" +
            "Cara memperbarui:\n" +
            "1. Buka halaman unduhan APK Anda (misalnya GitHub Actions atau Releases).\n" +
            "2. Unduh APK terbaru, lalu pasang di atas aplikasi yang lama.\n" +
            "3. Nama, kontak, dan riwayat chat tetap ada.\n\n" +
            (if (saved.isEmpty()) "Tautan unduhan belum diatur." else "Tautan unduhan:\n$saved")

        MaterialAlertDialogBuilder(ctx)
            .setTitle("Pembaruan APK")
            .setMessage(msg)
            .setPositiveButton("Buka halaman unduhan") { _, _ ->
                if (saved.isEmpty()) askUpdateUrl(ctx, openAfter = true) else openUrl(ctx, saved)
            }
            .setNeutralButton("Atur tautan") { _, _ -> askUpdateUrl(ctx, openAfter = false) }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun askUpdateUrl(ctx: Context, openAfter: Boolean) {
        val input = EditText(ctx).apply {
            hint = "https://github.com/akun/repo/actions"
            setText(Prefs.getUpdateUrl(ctx))
            setSingleLine(true)
            setPadding(48, 32, 48, 32)
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle("Tautan halaman unduhan")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                var url = input.text.toString().trim()
                if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
                    url = "https://$url"
                }
                Prefs.setUpdateUrl(ctx, url)
                if (url.isNotEmpty() && openAfter) openUrl(ctx, url)
                else Toast.makeText(ctx, "Tautan disimpan", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun openUrl(ctx: Context, url: String) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(ctx, "Tidak bisa membuka tautan (perlu internet & browser)", Toast.LENGTH_LONG).show()
        }
    }
}
