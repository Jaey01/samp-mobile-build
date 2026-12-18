# SA-MP Mobile

Client multiplayer SA-MP native Android untuk **GTA: San Andreas Android v2.10** (launcher Java + pustaka native C++ `libSAMPMOBILE.so`), mendukung build dua arsitektur `arm64-v8a` dan `armeabi-v7a`.

> Untuk hak cipta, komponen pihak ketiga, dan pernyataan kepatuhan, lihat [NOTICE](NOTICE).

![Layar utama launcher](images/4.jpg)

---

## Ringkasan Proyek

Proyek ini terus dikembangkan di atas arsitektur open source Alyn SA-MP Mobile. Launcher Android ditulis ulang dan didesain ulang, banyak crash tingkat dasar dan masalah kompatibilitas sistem modern diperbaiki, stabilitas diperkuat, dan dukungan pemuatan banyak mod ditambahkan (ekosistem mod lima-dalam-satu). Semuanya sudah diverifikasi lewat uji multiplayer di perangkat asli. Jika menemukan masalah saat memakainya, silakan kirim Issue.

Proyek ini dirawat dan diperbarui secara tidak berkala, tetap sepenuhnya terbuka dan transparan, tanpa logika tersembunyi atau fitur privat. Repositori ini tidak berisi resource game maupun font komersial; semua file runtime diekstrak sendiri oleh pengguna dari salinan game pribadinya. Silakan build, modifikasi, dan Fork dengan bebas; versi turunan wajib dirilis open source dengan lisensi **GNU GPL v3.0** yang sama.

---

## Persiapan Resource

Demi kepatuhan hak cipta, repositori ini hanya menyediakan kode sumber dan dependensi open source. Sebelum membangun dan menjalankan client dari nol, siapkan resource eksternal berikut:

| Resource | Keterangan | Wajib? | Cara menaruh / memakai |
|---|---|---|---|
| **Paket instalasi GTA:SA Android v2.10** | Mengekstrak `libGTASA.so`, `libImmEmulatorJ.so`, dan aset APK ringan (mendukung APK standar ~26 MB, Split APK, dan APK gabungan 2 GB+; skrip otomatis melewati resource besar) | Wajib untuk compile APK | Setelah dipasang di ponsel, jalankan `prepare_gtasa.py --from-adb` (disarankan), atau taruh di `dist/` lalu ekstrak dengan `--apk` |
| **Data game GTA:SA Android v2.10** | Menyediakan peta dasar, model, animasi, dan tekstur single player sekitar 2,4 GB (APK biasa ~26 MB tidak berisi data ini, perlu `.obb`; `.xapk`/`.apks` diekstrak dulu) | Wajib untuk membuat paket data | Taruh `.obb` `main`/`patch` (atau `.apk` lengkap 2 GB+) langsung di `dist/` di direktori root; skrip mengenali otomatis urutan `main` → `patch` |
| **GTA:SA PC + SA-MP 0.3.7** | Menyediakan `SAMP.img`, `SAMP.ide`, `SAMPCOL.img`, dan tekstur TextDraw PC (tidak perlu paket gabungan mobile pihak ketiga) | Wajib untuk membuat paket data | Saat menjalankan `build_gamedata.py`, tentukan direktori instalasi di komputer dengan `--pc-samp` |
| **Font Mandarin open source** (misalnya Noto Sans SC) | Menghasilkan `SAMP/fonts/chinese.ttf` agar teks Mandarin tampil | Opsional (disarankan untuk server Mandarin) | Taruh di `dist/` dengan nama file yang mengandung `font` (mendukung `.ttf` / `.ttc` / `.otf`); jika dilewati, otomatis memakai Roboto bawaan |

> **Catatan tentang GTA:SA Android v2.10:**
> - Google Play kini sudah diperbarui ke v2.11+, tata letak memori dasarnya tidak kompatibel dengan client ini, jadi pastikan memakai **v2.10**.
> - `tools/prepare_gtasa.py` otomatis mengenali dan membuang injeksi Fastman92 (`libFastman92pluginLoader.so`) pada paket patch v2.10 yang umum, lalu memulihkan `JNI_OnLoad`/`JNI_OnUnload` asli.
> - Jika paket instalasi hanya berisi `arm64-v8a` 64-bit (tanpa `armeabi-v7a` 32-bit), ponsel 64-bit modern tetap bisa langsung compile dan jalan; pemeriksaan build hanya memberi peringatan dan tidak memblokir.

---

## Lingkungan Kompilasi

| Alat / Komponen | Versi yang dibutuhkan | Keterangan |
|---|---|---|
| **JDK** | **17 – 21** (disarankan JDK 21) | Gradle 8.13 tidak mendukung JDK 25+ (akan muncul error `major version 69`) |
| **Android SDK** | `compileSdk 35` / `targetSdk 35` / `minSdk 24` | Perlu memasang Platform 35 dan Build-Tools 35 |
| **Android NDK** | **`25.1.8937393`** | Sudah dikunci di `app/build.gradle` |
| **CMake** | **`3.22.1`** (atau versi kompatibel) | Bisa dipasang lewat Android Studio SDK Manager |
| **Gradle** | **8.13** (Wrapper sudah ada di repositori) | Tidak perlu dipasang global |
| **Python 3** | 3.10+ | Untuk menjalankan skrip di `tools/`; `build_gamedata.py` membutuhkan `numpy` |

---

## Alur Build dan Deploy

### 1. Clone repositori dan atur `local.properties`

```bash
git clone https://github.com/XiaoNiaoa/samp-mobile.git
cd samp-mobile
cp local.properties.example local.properties
```

Isi path Android SDK di komputer pada `local.properties` (dibuat otomatis saat proyek dibuka dengan Android Studio):

```properties
# Windows
sdk.dir=C\:\\Users\\<YourUser>\\AppData\\Local\\Android\\Sdk

# macOS / Linux
# sdk.dir=/Users/<YourUser>/Library/Android/sdk
```

### 2. Ekstrak file runtime GTA:SA v2.10

Pasang APK GTA:SA v2.10 di ponsel terlebih dahulu (tidak perlu mengimpor paket data single player, `data`/`obb` boleh kosong), lalu jalankan skrip untuk mengekstrak (path tujuan sudah masuk `.gitignore`; setiap ekstraksi otomatis membersihkan aset lama dan menghapus injeksi Fastman92):

```bash
# Cara A (disarankan): sambungkan ADB dan ekstrak langsung dari ponsel
python tools/prepare_gtasa.py --from-adb

# Cara B: ekstrak dari direktori APK atau Split-APK lokal
python tools/prepare_gtasa.py --apk dist/gtasa_2.10.apk

# Bersihkan file milik pihak lain yang diekstrak ke lokal
python tools/prepare_gtasa.py --clean
```

### 3. Compile APK

Paket Debug tidak membutuhkan konfigurasi signing atau `google-services.json`, hasilnya ada di `app/build/outputs/apk/debug/samp.apk`:

```powershell
# Windows (PowerShell) — jika JDK default >= 25, tentukan dulu JDK 17–21
# $env:JAVA_HOME = "C:\Path\To\jdk-21"
.\gradlew.bat assembleDebug
```

```cmd
:: Windows (CMD)
set JAVA_HOME=C:\Path\To\jdk-21
gradlew.bat assembleDebug
```

```bash
# macOS / Linux
./gradlew assembleDebug
```

> Jika hanya melakukan pengecekan compile kode sumber/C++ tanpa menjalankan sungguhan (file GTA:SA belum diekstrak), tambahkan `-PskipGtasaCheck=true`.
>
> - **Signing Release (opsional)**: atur `SAMP_STORE_FILE`, `SAMP_STORE_PASSWORD`, `SAMP_KEY_ALIAS`, `SAMP_KEY_PASSWORD` di `local.properties` atau variabel lingkungan, lalu jalankan `./gradlew assembleRelease` (jangan pernah meng-commit file keystore).
> - **Firebase Crashlytics (opsional)**: ikuti `app/google-services.json.example` dan taruh `app/google-services.json`, maka otomatis aktif; default nonaktif.

### 4. Buat paket data (`.zip`) dan impor sekali ketuk di launcher

1. Taruh `.obb` `main`/`patch` GTA:SA v2.10 (atau `.apk` lengkap 2 GB+) di `dist/` pada direktori root repositori;
2. (Opsional) taruh font Mandarin (misalnya `font.ttf` / `font.ttc` / `font.otf`) di `dist/`;
3. Tentukan direktori GTA:SA PC yang sudah terpasang **SA-MP 0.3.7**, lalu jalankan satu perintah untuk membuat `dist/gamedata.zip` secara otomatis:

```bash
python tools/build_gamedata.py --pc-samp "D:\Program Files (x86)\Rockstar Games\GTA San Andreas"
```

> Parameter opsional: `--gtasa` (tentukan path OBB/APK manual), `--cjk-font` (tentukan font manual), `--out` (default `dist/gamedata.zip`; jika diisi path direktori, hasilnya berupa folder terpisah), `--keep-audio` (pertahankan audio lengkap), `--scm-dir` (ganti skrip).

**Impor sekali ketuk di ponsel:**
1. Salin `dist/gamedata.zip` ke direktori mana pun di ponsel (misalnya `Download/`), tidak perlu mengutak-atik `Android/data/` secara manual;
2. Pasang dan buka `SA-MP Mobile`, lalu di **Pengaturan → Multiplayer → Impor .zip Sekali Ketuk** (atau ikuti popup saat masuk server) pilih file tersebut;
3. Launcher otomatis mengekstrak secara streaming ke direktori `files/` miliknya sendiri, sambil mempertahankan `settings.json` dan daftar server yang sudah ada, sehingga sepenuhnya menghindari masalah izin direktori dan salah tingkat folder di Android 14.

### 5. Latar belakang launcher kustom (opsional)

Beri nama `launcher_backdrop.jpg` (`.png` / `.webp` juga bisa) pada sebuah gambar landscape, taruh di `app/src/main/res/drawable-nodpi/`, lalu compile ulang untuk mengganti latar gradasi default; hapus file tersebut untuk kembali ke default.

- Ukuran yang disarankan **2400×1080** (20:9); rasio lain dipotong dari tengah hingga memenuhi layar. Sekitar 1/10 bagian paling kiri tertutup bar navigasi, jadi jangan taruh objek utama di sana.
- Nama file harus huruf kecil semua dan hanya satu salinan (dalam satu direktori tidak boleh ada dua ekstensi sekaligus).
- Di atas gambar ditumpuk lapisan gelap dan panel semi-transparan agar teks tetap terbaca; transparansinya diatur di `res/values/colors.xml` pada `ui_backdrop_scrim` (lapisan gelap) dan `ui_glass` (panel).

---

## Validasi dan Pengujian Otomatis Lokal

Validasi berikut bisa dijalankan tanpa perangkat asli atau emulator:

- **Penjaga tata letak saat kompilasi dual ABI**: `app/src/main/cpp/SAMPMOBILE/AbiGuards.cpp` memverifikasi lebar pointer, tipe RakNet, ukuran paket sinkronisasi SA-MP, dan tata letak struct engine inti GTA:SA saat mengompilasi `arm64-v8a` / `armeabi-v7a`.
- **Unit test JUnit**: `./gradlew testDebugUnitTest`
- **Pemeriksaan statis dan artefak lintas platform** (hanya butuh pustaka standar Python 3):

  ```bash
  # Periksa status repositori open source
  python tools/selfcheck.py

  # Periksa ekstraksi lengkap dan hasil paket dual ABI
  python tools/selfcheck.py --require-gtasa --require-apk
  ```

---

## Pratinjau Antarmuka

![Manajemen mod dan patch](images/1.jpg)

![Pengaturan game dan tema kustom](images/2.jpg)

![Galeri tangkapan layar dan tampilan di perangkat asli](images/3.jpg)

---

## Pertanyaan Umum

- **Error `Unsupported class file major version 69`**: `JAVA_HOME` saat ini adalah JDK 25+, ganti ke JDK 17–21 lalu build ulang.
- **AML / MonetLoader gagal dimuat di Android 14+**: pertahankan `useLegacyPackaging = true` di `app/build.gradle` dan `android:allowNativeHeapPointerTagging="false"` di `AndroidManifest.xml`.
- **Mengunduh dependensi Gradle pertama kali lambat**: `settings.gradle` sudah dikonfigurasi dengan fallback mirror setelah sumber resmi.

---

## Lisensi dan Disclaimer

Kode asli maupun hasil modifikasi proyek ini dirilis open source dengan **GNU General Public License v3.0**; teks lengkap lisensi ada di [LICENSE](LICENSE), dan daftar lisensi komponen pihak ketiga ada di [third_party/licenses/THIRD_PARTY_NOTICES.md](third_party/licenses/THIRD_PARTY_NOTICES.md).

Proyek ini dikembangkan lanjut dari arsitektur open source Alyn SA-MP Mobile dengan mempertahankan pernyataan kepemilikan file aslinya. Proyek ini tidak berafiliasi dengan Rockstar Games, Take-Two Interactive, maupun tim resmi SA-MP, dan tidak mendistribusikan binary milik Rockstar, paket data game, atau font komersial. Detailnya ada di [NOTICE](NOTICE).
