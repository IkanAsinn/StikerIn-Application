# Stikerin — panduan proyek untuk Claude Code
 
Stikerin adalah app Android gratis tanpa iklan untuk membuat stiker WhatsApp dari foto, GIF, atau video, lalu mengekspornya sebagai sticker pack. Semua proses (hapus background, efek, encode) berjalan di HP, tanpa server. Server hanya untuk backup opsional di fase akhir.
 
Baca file ini sampai habis sebelum mengubah kode. Kalau ada yang bertentangan dengan permintaan saya di chat, ikuti chat dan sebutkan konfliknya.
 
## Aturan kerja
 
- **Bekerja per fase** (lihat Roadmap). Selesaikan satu fase, pastikan build hijau, lalu berhenti dan laporkan. Jangan lanjut ke fase berikutnya tanpa saya minta.
- **Build:** laptop saya mungkin tidak punya JDK/Android SDK. Cek dulu (`java -version`, `$ANDROID_HOME`). Kalau ada, jalankan `./gradlew assembleDebug testDebugUnitTest` secara lokal. Kalau tidak ada, push ke branch dan pantau GitHub Actions dengan `gh run watch`, lalu perbaiki sampai hijau. Jangan bilang "selesai" sebelum build benar-benar hijau.
- **Versi library:** jangan menebak dari ingatan. Cek versi stabil terbaru (AGP, Kotlin, Compose BOM, Hilt, Room, ML Kit, Media3, Coil) sebelum menulis `libs.versions.toml`.
- **Commit:** kecil dan sering, pesan gaya Conventional Commits (`feat:`, `fix:`, `chore:`). Kerja di branch `phase-N`, lalu buka PR ke `main`.
- **Kode dalam bahasa Inggris** (nama kelas, fungsi, komentar). **Teks UI dalam bahasa Indonesia**, semuanya di `strings.xml`, tidak ada string hardcode di Composable.
- **Tes:** setiap logika non-UI (encoder, SizeFitter, PackValidator, efek, MaskOps, repository) punya unit test. ViewModel diuji dengan Turbine.
- Kalau ada keputusan yang sulit dibatalkan atau ambigu, tanyakan dulu.
## Tech stack
 
| Area | Pilihan |
| --- | --- |
| Bahasa | Kotlin 2.x, Coroutines + Flow |
| UI | Jetpack Compose + Material 3, Navigation Compose (type-safe routes) |
| DI | Hilt |
| Data | Room (layer disimpan sebagai JSON via kotlinx.serialization), DataStore |
| Hapus background | ML Kit Subject Segmentation (on-device) |
| Gambar | Coil 3, Android Canvas/Bitmap, ColorMatrix |
| GIF | ImageDecoder / AnimatedImageDrawable |
| Video | Media3 (ExoPlayer, Transformer) + MediaMetadataRetriever |
| WebP statis | `Bitmap.compress(WEBP_LOSSY)` dengan loop kualitas |
| WebP animasi | libwebp (git submodule) lewat NDK + CMake + JNI |
| Font | Font OFL bawaan + Downloadable Fonts (Google Fonts) + impor .ttf/.otf |
| Build | Gradle KTS + version catalog, GitHub Actions |
| minSdk / targetSdk | 28 / terbaru |
| Package | `com.ikanasinn.stikerin` (final, jangan diganti: dipakai sebagai authority provider WhatsApp) |
 
## Arsitektur
 
MVVM satu arah: Composable mengirim aksi ke ViewModel, ViewModel memanggil repository dan engine di `core/*`, lalu `UiState` mengalir balik sebagai `StateFlow`.
 
Modul Gradle:
 
```text
stikerin/
├── .github/workflows/build-apk.yml
├── gradle/libs.versions.toml
├── app/                         # merangkai NavHost, Hilt app, Manifest + provider
├── core/
│   ├── model/                   # data class murni
│   ├── database/                # Room entity, dao
│   ├── data/                    # PackRepository, StickerRepository, FileStore
│   ├── designsystem/            # tema, warna, tipografi, komponen bersama
│   ├── segmentation/            # wrapper ML Kit, MaskOps (feather, erode, smart edge)
│   ├── effects/                 # Pixelate, JpegCrush, ColorBoost, Noise
│   ├── fonts/                   # FontCatalog, Downloadable Fonts, impor font
│   ├── media/                   # GifFrameSource, VideoFrameSource
│   ├── webp/                    # StaticWebpEncoder, AnimatedWebpEncoder (JNI), SizeFitter
│   ├── sync/                    # backup opsional: AppAuth, WorkManager, klien API
│   └── whatsapp/                # StickerContentProvider, PackValidator, WhatsAppExporter
└── feature/
    ├── home/                    # daftar pack
    ├── pack/                    # detail pack, urutkan, tray icon, ekspor
    ├── picker/                  # pilih foto / GIF / video
    ├── editor/
    │   ├── canvas/              # StickerCanvas, zoom/geser
    │   ├── mask/                # BrushTool, MaskHistory (undo/redo)
    │   ├── text/                # TextLayer, FontPicker, gaya dan jarak
    │   ├── image/               # ImageLayer, mask per gambar
    │   ├── effect/              # preset dan slider efek kualitas
    │   └── timeline/            # trim GIF/video
    └── settings/
```
 
`feature/*` hanya bergantung ke `core/*`, tidak ke fitur lain.
 
## Model data
 
Editor bersifat non-destruktif: sumber asli, mask, dan layer disimpan terpisah. WebP hanya hasil render terakhir, jadi stiker selalu bisa diedit ulang.
 
```kotlin
data class StickerPack(
    val id: String, val name: String, val author: String,
    val isAnimated: Boolean,       // WhatsApp: satu pack tidak boleh campur
    val trayIconPath: String?,     // PNG 96x96
    val version: Int,              // naik setiap pack diubah
)
 
data class Sticker(
    val id: String, val packId: String, val order: Int,
    val source: StickerSource,
    val maskPath: String?,         // null = background asli
    val keepBackground: Boolean,
    val layers: List<Layer>,       // urutan = urutan gambar (bawah ke atas)
    val emojis: List<String>,      // 1–3 emoji
    val effect: QualityEffect?,    // null = kualitas asli
    val renderedPath: String?,
    val autoFit: Boolean,          // "Rapatkan otomatis": hasil diperbesar ke isi stiker (hanya statis)
)
 
sealed interface StickerSource {
    data class Image(val path: String) : StickerSource
    data class Gif(val path: String, val trimStartMs: Long, val trimEndMs: Long) : StickerSource
    data class Video(val path: String, val trimStartMs: Long, val trimEndMs: Long) : StickerSource
}
 
sealed interface Layer {
    data class Text(
        val text: String, val fontId: String, val sizeSp: Float,
        val colorArgb: Int, val bold: Boolean, val allCaps: Boolean,
        val align: TextAlign, val letterSpacingEm: Float, val lineHeight: Float,
        val curveDeg: Float,
        val outline: Stroke?, val shadow: Shadow?, val background: TextBackground?,
        val x: Float, val y: Float, val scale: Float, val rotationDeg: Float,
    ) : Layer
    data class Image(
        val path: String, val maskPath: String?, val opacity: Float,
        val x: Float, val y: Float, val scale: Float, val rotationDeg: Float,
    ) : Layer
}
 
data class QualityEffect(
    val resolutionPx: Int,         // 16–512
    val jpegQuality: Int,          // 1–100
    val saturation: Float,         // -1..2
    val noise: Float,              // 0..1
    val keepTextSharp: Boolean,
)
```
 
File disimpan di `filesDir/packs/<packId>/`.

Semua id (pack, stiker, layer) adalah UUIDv7 dari `Ids.newId()` di `core/model`, sama seperti server backup. Jangan pakai `UUID.randomUUID()`. Pack dari versi lama mendapat id baru saat start (`LegacyIdMigration`); id lamanya disimpan sebagai `whatsapp_identifier`, jadi selalu pakai `pack.whatsAppId` (bukan `pack.id`) untuk semua yang dikirim ke WhatsApp.
 
## Aturan format WhatsApp (wajib lolos PackValidator)
 
| Item | Syarat |
| --- | --- |
| Stiker statis | WebP 512×512, maks 100 KB |
| Stiker animasi | WebP animasi 512×512, maks 500 KB, durasi maks 10 detik, durasi per frame minimal 8 ms |
| Tray icon | PNG 96×96, maks 50 KB |
| Isi pack | 3–30 stiker, tidak boleh campur statis dan animasi |
| Emoji | 1–3 per stiker |
 
Untuk integrasi, ikuti kontrak dari sample resmi [WhatsApp/stickers](https://github.com/WhatsApp/stickers) (folder Android): kolom ContentProvider, authority, intent `com.whatsapp.intent.action.ENABLE_STICKER_PACK` dengan extra `sticker_pack_id`, `sticker_pack_authority`, `sticker_pack_name`, deklarasi `<queries>` untuk `com.whatsapp` dan `com.whatsapp.w4b`, dan cara mengecek apakah pack sudah ditambahkan. Baca kode sample itu sebelum menulis `core/whatsapp`, jangan mengandalkan ingatan. Naikkan `version` pack setiap ada perubahan supaya WhatsApp memuat ulang.
 
`SizeFitter`: turunkan kualitas WebP bertahap; untuk animasi turunkan juga fps (20 → 15 → 10) lalu jumlah frame, sampai ukuran di bawah batas. Kalau tetap gagal, kembalikan error yang jelas ke UI.
 
## Detail fitur
 
**Hapus background:** ML Kit menghasilkan mask. Toggle "Hapus otomatis" (mati = pakai background asli). Editor tidak pernah menjalankannya sendiri saat dibuka: pengguna yang menyalakan toggle. Brush Hapus/Pulihkan dengan ukuran dan feather, cursor lingkaran, zoom dan geser dua jari, undo/redo. "Smart edge" (opsional): brush hanya mengubah piksel yang warnanya mirip titik awal sapuan. Tepi mask selalu diberi feather 1–2 px dan sedikit dikecilkan supaya tidak ada garis putih. Latar pratinjau bisa diganti kotak-kotak, putih, atau hitam.
 
**Rapatkan otomatis:** WhatsApp selalu 512×512, jadi objek kecil (setelah hapus background, atau PNG transparan) menyisakan banyak ruang kosong. Saat render, kotak sekeliling piksel yang tidak transparan (alpha ≥ 16) dihitung dari gabungan sumber, mask, dan semua layer; isinya dipusatkan dan diperbesar sampai sisi terpanjangnya 92% kanvas (zoom maksimal 6×). Stiker yang sisi terpanjangnya sudah ≥ 87% kanvas, misalnya foto lebar dengan "Pas", tidak diubah. Layer digambar ulang dengan transformasi itu supaya teks tetap tajam. Toggle per stiker di tab Mask, default hidup, hanya untuk stiker statis. Kanvas editor tidak ikut berubah; hasilnya terlihat setelah disimpan. Kecuali di tab Efek saat ada efek: pratinjaunya ikut diperbesar supaya sama dengan hasil akhir (di tab lain tidak, karena posisi sentuhan harus cocok dengan gambar). Di backup, nilainya ada di `sourceOptions.autoFit` dan hanya ditulis kalau mati. `AutoFitMigration` merender ulang semua stiker statis lama satu kali saat update; versi pack naik tanpa mengubah urutan di Beranda dan tanpa dianggap perubahan oleh backup.

**Teks:** banyak font dengan kategori (Sans, Serif, Display, Tulisan, Mono, Punyaku). Font bawaan berlisensi OFL harus bisa dipakai offline. Katalog Google Fonts diunduh saat dipilih. Font impor .ttf/.otf disalin ke penyimpanan app. Pengaturan: ukuran, jarak huruf, jarak baris, lengkung, rata kiri/tengah/kanan, kapital, tebal, warna, outline, bayangan, dan latar teks. Teks bisa digeser, dicubit untuk skala, dan diputar.
 
**Gambar tambahan:** layer gambar dari galeri atau dari stiker pack lain, masing-masing dengan hapus background sendiri, transparansi, dan urutan layer (geser untuk mengurutkan, sembunyikan).
 
**Efek kualitas (meme burik):** preset Asli, Burik (48 px), Pixel (24 px), Deep fried (JPEG 5, saturasi tinggi), plus slider resolusi, kualitas JPEG, saturasi, dan noise. Efek diterapkan saat render: perkecil ke `resolutionPx`, kompres JPEG pada RGB lalu dekode, tambah saturasi dan noise, perbesar lagi ke 512 dengan nearest-neighbor. Alpha diproses terpisah (ikut diperkecil supaya tepinya bergerigi) karena JPEG tidak punya transparansi. Kalau `keepTextSharp` aktif, layer teks digambar setelah efek. Untuk animasi, efek dijalankan per frame.
 
**Animasi:** GIF dan video, trim dengan handle di strip frame, pilihan fps, dan perkiraan ukuran file secara langsung.
 
**Ditunda (jangan dibuat):** suara pada stiker. Itu menunggu API sticker pack WhatsApp mendukung audio.
 
## Desain UI
 
Rapi dan **tidak kartun**. Karya pengguna yang harus menonjol, bukan UI-nya.
 
- Warna: latar putih dan abu-abu netral (`#F4F4F5`, garis `#E4E4E7`), teks `#18181B`, teks sekunder `#52525B`. Aksen = hitam `#18181B` untuk tombol utama, toggle, dan pilihan aktif. Hijau `#1F9D55` **hanya** untuk aksi WhatsApp.
- Font UI: Inter. Sudut 10–12 px. Tanpa maskot, ilustrasi lucu, emoji dekoratif, gradien, atau bayangan berat. Ikon garis (Material Symbols Outlined atau sejenisnya).
- Area sentuh minimal 48 dp. Kontras teks minimal 4.5:1. Dukung dark mode lewat token tema.
- Layar: Beranda (daftar pack + tombol "Stiker baru"), Detail pack (grid 3 kolom, tray icon, progres "9 / 30 stiker", tombol "Tambahkan/Perbarui di WhatsApp"), dan Editor dengan bottom bar 5 tab: Mask, Teks, Gambar, Efek, Animasi. Tab Teks punya dua sub-tab: Font serta Gaya dan jarak. Header editor: tutup, undo, redo, Simpan. Kanvas di atas dengan latar kotak-kotak, panel kontrol di bawah.
## Roadmap
 
Setiap fase menghasilkan APK yang bisa saya coba di HP.
 
1. **Fase 0 — Fondasi:** struktur modul, version catalog, tema dan design system, Hilt, Room, navigasi kosong, workflow CI yang menghasilkan APK debug sebagai artifact.
2. **Fase 1 (v0.1) — Pack statis:** pilih foto, crop 512×512, encode WebP, kelola pack (buat, ganti nama, urutkan, hapus, tray icon, emoji), ContentProvider, tambah ke WhatsApp. Selesai kalau pack 3 stiker berhasil masuk WhatsApp.
3. **Fase 2 (v0.2) — Hapus background:** ML Kit, toggle, brush, feather, undo/redo, latar pratinjau.
4. **Fase 3 (v0.3) — Teks, gambar, efek:** layer teks lengkap dengan font, layer gambar, urutan layer, efek kualitas.
5. **Fase 4 (v0.4) — Animasi:** GIF/video, trim, libwebp via NDK, SizeFitter ≤ 500 KB.
6. **Fase 5 (v0.5) — Smart edge** dan penghalusan tepi.
7. **Fase 6 (v1.0) — Backup dan rilis:** ekspor/impor .zip per pack, sync opsional (lihat di bawah), onboarding, rilis APK di GitHub Releases.
## Backup (fase 6)

- App tetap offline-first, login opsional. Semua kode ada di `core/sync`; UI-nya di bagian Backup pada `feature/settings`.
- Login: Authentik milik saya (OIDC), AppAuth-Android dengan authorization code + PKCE, public client, redirect `com.ikanasinn.stikerin:/oauth2redirect`, scope `openid profile offline_access stikerin-roles`. AuthState dienkripsi dengan kunci AES-GCM dari Android Keystore.
- Konfigurasi lewat Gradle property `stikerin.backup.authIssuer`, `stikerin.backup.authClientId`, `stikerin.backup.apiUrl` (lihat README). Nilai bawaan di `gradle.properties` memakai server produksi. Kalau nilainya `example.com`, bagian Backup menampilkan "belum tersedia".
- API di repo terpisah `StikerIn-API`: ASP.NET Core (controller), Dapper + stored function PostgreSQL (tanpa EF Core), file di SeaweedFS lewat presigned URL S3, kuota per user. Semua id UUIDv7; server menolak versi lain.
- Endpoint (semua di bawah `/api/v1`, respons dibungkus `{ success, message, data, errors }`):
  `GET /users/me`, `DELETE /users/me` (hapus akun dan semua backup), `GET /packs?since=` (cursor `nextSince`), `GET /packs/{id}`, `POST /packs` (pack baru), `PUT /packs/{id}` dengan `baseVersion` di body (409 kalau versi server berbeda), `DELETE /packs/{id}`, `POST /files/upload-url`, `POST /files/{id}/confirm`, `GET /files/{id}/download-url`.
- Isi backup: sumber asli (foto/GIF/video), mask, gambar layer, font impor, dan tray. WebP tidak diupload; dirender ulang saat restore. Di JSON layer, path diganti `fileId`/`maskFileId`, font impor jadi `fontFileId` + `fontName`; fps dan crop animasi ada di `sourceOptions`.
- Sync lewat WorkManager (otomatis saat ada perubahan, periodik 6 jam, dan tombol "Sinkronkan sekarang"): hapus dulu, lalu tarik perubahan server sejak cursor, lalu kirim pack lokal yang berubah (`version != synced_version`). File diupload dulu (dilewati kalau sha256-nya sudah ada), lalu metadata. Kalau konflik, salinan server dipakai dan versi lokal disimpan sebagai pack baru "(konflik)". Pack yang dihapus di HP lain tapi diubah di HP ini disimpan sebagai pack baru.
- `LiveApiSyncTest` menjalankan dua "HP" terhadap API sungguhan kalau `STIKERIN_LIVE_API` dan `STIKERIN_LIVE_TOKEN_URL` diisi; tanpa itu dilewati.
## Distribusi
 
APK hanya dibagikan lewat GitHub Releases (belum ke Play Store). CI membangun APK debug di setiap push ke `main` dan melampirkannya ke Release di setiap tag `v*`. Signing release memakai keystore dari GitHub Secrets saat sudah diminta.
 
