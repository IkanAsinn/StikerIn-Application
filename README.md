<p align="center">
  <img src="docs/assets/logo.svg" width="112" alt="Logo Stikerin">
</p>

<h1 align="center">Stikerin</h1>

App Android gratis tanpa iklan untuk membuat stiker WhatsApp dari foto, GIF, atau video, lalu menambahkannya ke WhatsApp sebagai sticker pack.

Semua proses berjalan di HP, tanpa server: hapus background, efek, dan encode WebP.

## Fitur

- **Pack stiker.** Buat, ganti nama, urutkan, dan hapus pack. Atur tray icon dan 1–3 emoji per stiker, lalu tambahkan atau perbarui pack di WhatsApp.
  - Pack statis dan pack animasi dipisah, karena WhatsApp tidak mengizinkan keduanya campur dalam satu pack.
- **Hapus background.**
  - Hapus otomatis dengan ML Kit Subject Segmentation, berjalan on-device.
  - Brush Hapus/Pulihkan dengan ukuran dan feather, zoom dan geser dua jari, serta undo/redo.
  - Smart edge: brush hanya mengubah warna yang mirip dengan titik awal sapuan.
  - Tepi selalu dihaluskan supaya tidak ada garis atau halo putih.
  - Background tidak dihapus otomatis saat editor dibuka; nyalakan toggle "Hapus otomatis" kalau mau.
- **Rapatkan otomatis.** Objek yang kecil di kanvas 512×512 (misalnya setelah hapus background) diperbesar sampai hampir memenuhi stiker. Bisa dimatikan per stiker di tab Mask.
- **Teks.**
  - Font bawaan berlisensi OFL yang bisa dipakai offline, katalog Google Fonts, dan impor font `.ttf`/`.otf`.
  - Pengaturan ukuran, jarak huruf, jarak baris, lengkung, rata kiri/tengah/kanan, kapital, tebal, warna, outline, bayangan, dan latar teks.
- **Gambar tambahan.** Layer dari galeri atau dari stiker lain, masing-masing dengan hapus background, transparansi, dan urutan layer.
- **Efek kualitas ("meme burik").** Preset Asli, Burik, Pixel, dan Deep fried, plus slider resolusi, kualitas JPEG, saturasi, dan noise.
- **Stiker animasi dari GIF atau video.**
  - Trim dengan strip frame, pilihan 10/15/20 fps, dan perkiraan ukuran file.
  - Pratinjau bisa diputar langsung di kanvas.
  - Ukuran otomatis diturunkan sampai ≤ 500 KB.

Editornya non-destruktif: sumber asli, mask, dan layer disimpan terpisah. Karena itu stiker selalu bisa diedit ulang.

## Unduh

Unduh APK `stikerin-vX.Y.Z.apk` dari [GitHub Releases](https://github.com/IkanAsinn/StikerIn-Application/releases). APK ini ditandatangani dengan keystore rilis. Artifact `stikerin-debug` dari build CI hanya untuk pengujian, jangan dipasang di HP yang dipakai sehari-hari: APK debug tidak bisa di-update ke versi rilis tanpa uninstall, dan uninstall menghapus semua pack.

Syarat HP: Android 9 (API 28) atau lebih baru. Untuk hapus background otomatis, HP juga perlu Google Play services.

## Membangun dari source

Yang dibutuhkan:

- JDK 21
- Android SDK dengan platform `android-37.2` dan build-tools `37.0.0`
- NDK `30.0.16248370` dan CMake `4.1.2` untuk encoder WebP animasi

Versi NDK dan CMake diambil dari `gradle/libs.versions.toml`.

Clone beserta submodule libwebp:

```bash
git clone --recurse-submodules https://github.com/IkanAsinn/StikerIn-Application.git
```

Kalau sudah terlanjur clone tanpa submodule:

```bash
git submodule update --init --recursive
```

Build APK debug dan jalankan unit test:

```bash
./gradlew assembleDebug testDebugUnitTest
```

APK-nya ada di `app/build/outputs/apk/debug/`.

Tes native encoder WebP animasi jalan di host, tanpa HP:

```bash
cmake -S core/webp/src/test/cpp -B build/native-test -DCMAKE_BUILD_TYPE=Release
```

```bash
cmake --build build/native-test -j4
```

```bash
ctest --test-dir build/native-test --output-on-failure
```

## Struktur proyek

Arsitekturnya MVVM satu arah. Composable mengirim aksi ke ViewModel, ViewModel memanggil repository dan engine di `core/*`, lalu `UiState` mengalir balik sebagai `StateFlow`. Modul `feature/*` hanya bergantung ke `core/*`.

| Modul | Isi |
| --- | --- |
| `app` | NavHost, aplikasi Hilt, Manifest, provider WhatsApp |
| `core/model` | Data class murni (pack, stiker, layer, efek, crop) |
| `core/database` | Entity dan DAO Room |
| `core/data` | Repository, penyimpanan file, renderer stiker statis dan animasi |
| `core/designsystem` | Tema, warna, tipografi, komponen bersama |
| `core/segmentation` | Wrapper ML Kit, operasi mask (erode, feather, penghalusan tepi) |
| `core/effects` | Efek kualitas: pixelate, JPEG crush, saturasi, noise |
| `core/fonts` | Katalog font, Downloadable Fonts, impor font |
| `core/media` | Decoder GIF dan sumber frame video |
| `core/webp` | Encoder WebP statis, encoder animasi (libwebp lewat JNI), size fitter |
| `core/whatsapp` | ContentProvider, validator pack, ekspor ke WhatsApp |
| `core/testing` | Fake dan helper untuk tes |
| `feature/home` | Daftar pack |
| `feature/pack` | Detail pack, urutan, tray icon, ekspor |
| `feature/picker` | Pilih foto, GIF, atau video, lalu crop |
| `feature/editor` | Editor: Mask, Teks, Gambar, Efek, Animasi |
| `feature/settings` | Pengaturan |

Tech stack: Kotlin, Coroutines + Flow, Jetpack Compose + Material 3, Hilt, Room, DataStore, ML Kit, Coil 3, Media3, dan libwebp (NDK + CMake).

## Backup (opsional)

Pack bisa di-backup ke server [StikerIn-API](https://github.com/IkanAsinn/StikerIn-API) supaya bisa dipulihkan di HP lain. Login memakai Authentik (OIDC). Tanpa login, app berjalan sepenuhnya offline.

Nilai bawaan di `gradle.properties` memakai server produksi. Untuk server lain, timpa di `~/.gradle/gradle.properties` atau dengan `-P` saat build:

| Property | Isi |
| --- | --- |
| `stikerin.backup.authIssuer` | Issuer OIDC aplikasi di Authentik, mis. `https://auth.domainmu/application/o/stikerin/` |
| `stikerin.backup.authClientId` | Client ID provider OAuth2 (public client) |
| `stikerin.backup.apiUrl` | URL dasar API, mis. `https://api.domainmu/` |

Untuk build tanpa backup, isi alamatnya dengan `example.com`; bagian Backup di Pengaturan lalu menampilkan "belum tersedia".

Di Authentik, provider aplikasinya harus:

- client type **Public** (PKCE),
- redirect URI `com.ikanasinn.stikerin:/oauth2redirect`,
- scope `openid`, `profile`, `offline_access`, dan `stikerin-roles` (scope mapping peran untuk API).

## Batasan WhatsApp

Setiap pack dicek terhadap aturan berikut sebelum ditambahkan ke WhatsApp:

| Item | Syarat |
| --- | --- |
| Stiker statis | WebP 512×512, maksimal 100 KB |
| Stiker animasi | WebP animasi 512×512, maksimal 500 KB, durasi maksimal 10 detik, minimal 8 ms per frame |
| Tray icon | PNG 96×96, maksimal 50 KB |
| Isi pack | 3–30 stiker, tidak boleh campur statis dan animasi |
| Emoji | 1–3 per stiker |

## Roadmap

- [x] Fase 0: fondasi (modul, design system, CI)
- [x] Fase 1 (v0.1): pack statis dan tambah ke WhatsApp
- [x] Fase 2 (v0.2): hapus background
- [x] Fase 3 (v0.3): teks, gambar, efek
- [x] Fase 4 (v0.4): animasi dari GIF/video
- [x] Fase 5 (v0.5): smart edge dan penghalusan tepi
- [ ] Fase 6 (v1.0): backup (.zip dan sync opsional), onboarding, rilis. Sync opsional sudah ada.

## Lisensi pihak ketiga

- [libwebp](https://chromium.googlesource.com/webm/libwebp) dipakai dengan lisensi BSD.
- Font bawaan (Inter, Anton, Bebas Neue, Caveat, Lora, Pacifico, Space Mono) memakai SIL Open Font License. Teks lisensinya ada di folder `licenses` di assets modul `core/fonts`.
