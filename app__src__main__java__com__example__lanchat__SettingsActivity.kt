package com.example.lanchat

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvVersionValue).text = "v${versionName()} (build ${versionCode()})"

        findViewById<View>(R.id.rowPrivacy).setOnClickListener {
            showText("Kebijakan Privasi", PRIVACY_TEXT)
        }
        findViewById<View>(R.id.rowAbout).setOnClickListener {
            showText("Tentang", ABOUT_TEXT)
        }
        findViewById<View>(R.id.rowUpdate).setOnClickListener { showUpdate() }
        findViewById<View>(R.id.rowVersion).setOnClickListener {
            showText(
                "Versi APK",
                "Versi aplikasi: ${versionName()}\n" +
                    "Nomor build: ${versionCode()}\n" +
                    "Nama paket: $packageName\n\n" +
                    "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                    "Perangkat: ${Build.MANUFACTURER} ${Build.MODEL}"
            )
        }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    @Suppress("DEPRECATION")
    private fun versionCode(): Long = try {
        val pi = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
    } catch (e: Exception) {
        0L
    }

    private fun showText(title: String, message: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Tutup", null)
            .show()
    }

    private fun showUpdate() {
        val saved = Prefs.getUpdateUrl(this)
        val msg = "Versi terpasang: v${versionName()} (build ${versionCode()})\n\n" +
            "Aplikasi ini berjalan tanpa internet, jadi tidak memeriksa pembaruan otomatis.\n\n" +
            "Cara memperbarui:\n" +
            "1. Buka halaman unduhan APK Anda (misalnya GitHub Actions atau Releases).\n" +
            "2. Unduh APK terbaru, lalu pasang di atas aplikasi yang lama.\n" +
            "3. Nama dan daftar IP tersimpan tetap ada.\n\n" +
            (if (saved.isEmpty()) "Tautan unduhan belum diatur." else "Tautan unduhan:\n$saved")

        MaterialAlertDialogBuilder(this)
            .setTitle("Pembaruan APK")
            .setMessage(msg)
            .setPositiveButton("Buka halaman unduhan") { _, _ ->
                if (saved.isEmpty()) askUpdateUrl(openAfter = true) else openUrl(saved)
            }
            .setNeutralButton("Atur tautan") { _, _ -> askUpdateUrl(openAfter = false) }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun askUpdateUrl(openAfter: Boolean) {
        val input = EditText(this).apply {
            hint = "https://github.com/akun/repo/actions"
            setText(Prefs.getUpdateUrl(this@SettingsActivity))
            setSingleLine(true)
            setPadding(48, 32, 48, 32)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Tautan halaman unduhan")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                var url = input.text.toString().trim()
                if (url.isNotEmpty() && !url.startsWith("http://") && !url.startsWith("https://")) {
                    url = "https://$url"
                }
                Prefs.setUpdateUrl(this, url)
                if (url.isNotEmpty() && openAfter) openUrl(url)
                else Toast.makeText(this, "Tautan disimpan", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            Toast.makeText(this, "Tidak bisa membuka tautan (perlu internet & browser)", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val PRIVACY_TEXT =
            "LAN Chat menghormati privasi Anda.\n\n" +
            "Data yang disimpan di HP ini:\n" +
            "• Nama panggilan yang Anda ketik.\n" +
            "• Alamat IP Host terakhir dan daftar IP tersimpan.\n" +
            "• Tautan unduhan pembaruan (jika Anda mengisinya).\n" +
            "Data ini hanya ada di HP Anda dan tidak dikirim ke server mana pun. Menghapus data aplikasi atau mencopot aplikasi akan menghapusnya.\n\n" +
            "Pesan chat:\n" +
            "• Dikirim langsung antar HP lewat Wi-Fi atau hotspot yang sama, tanpa server dan tanpa internet.\n" +
            "• Tidak disimpan setelah aplikasi ditutup.\n" +
            "• Tidak dienkripsi. Orang lain yang berada di jaringan yang sama dan memiliki alat khusus berpotensi dapat membacanya, jadi jangan kirim kata sandi atau data sensitif.\n\n" +
            "Izin yang dipakai: Internet, status jaringan, dan status Wi-Fi, semata-mata untuk terhubung ke perangkat lain di jaringan lokal.\n\n" +
            "Aplikasi tidak memakai iklan, pelacak, analitik, kamera, mikrofon, lokasi, kontak, atau penyimpanan file."

        private const val ABOUT_TEXT =
            "LAN Chat\n\n" +
            "Aplikasi chat lokal antar HP lewat Wi-Fi atau hotspot yang sama, tanpa kuota internet.\n\n" +
            "Cara kerja:\n" +
            "• Satu HP menjadi Host (Buat Room), HP lain bergabung dengan mengetik IP Host.\n" +
            "• Host meneruskan pesan ke semua teman, jadi bisa chat bersama.\n" +
            "• Semua HP harus berada di jaringan yang sama."
    }
}
