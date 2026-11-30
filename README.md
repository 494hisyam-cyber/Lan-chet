# LAN Chat Modern APK (v3)

Aplikasi chat lokal Android dengan tampilan **Modern Dark Glass UI**, gelembung pesan (sent/received), input nama pengguna, ikon launcher gradasi modern, serta workflow GitHub Actions siap build.

## Auto Discovery + Auto Reconnect (v4)
- **Device ID**: tiap HP punya ID permanen (tersimpan di `Prefs`), ikut dikirim saat jabat tangan dan jawaban PING.
- **Auto Discovery** (`Discovery.kt`): memindai blok IP di sekitar IP sendiri dan IP kontak (mis. 10.83.0.x sampai 10.83.8.x), mencocokkan Device ID, lalu memperbarui IP kontak dan memindahkan riwayat chat.
- **Auto Reconnect**: `ChatService` memantau perubahan jaringan; saat berubah atau saat koneksi gagal, pemindaian dijalankan dan pesan tertunda dikirim ulang.
- Semua HP harus memakai versi ini (protokol jabat tangan ditambah 1 kolom).
