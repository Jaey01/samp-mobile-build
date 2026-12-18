# tools/

Direktori skrip persiapan build proyek, pengemasan paket data, dan pemeriksaan mandiri otomatis.

| Skrip | Kegunaan |
|---|---|
| `prepare_gtasa.py` | Sebelum build, mengekstrak `libGTASA.so`, `libImmEmulatorJ.so`, dan aset APK ringan ke lokal (sudah di `.gitignore`) dari perangkat ADB yang sudah terpasang GTA:SA v2.10 (`--from-adb`, disarankan) atau APK/Split-APK lokal (`--apk`); otomatis melewati direktori OBB berukuran besar dan membuang injeksi patch Fastman92; mendukung `--clean` untuk membersihkan sekali jalan |
| `selfcheck.py` | Skrip pemeriksaan mandiri otomatis lintas platform tanpa perangkat (pustaka standar Python 3); memeriksa file kepatuhan dan lisensi, batas minimum build/Manifest, garis merah anti-regresi, keselarasan ekspor JNI, header ELF `jniLibs` dual ABI, kelengkapan aset, kebersihan path, dan struktur hasil APK (opsional `--require-gtasa` / `--require-apk`) |
| `build_gamedata.py` | Hanya butuh GTA:SA Android 2.10 resmi (`--gtasa`) dan GTA:SA PC + SA-MP 0.3.7 resmi (`--pc-samp`); memecah, mengonversi, dan mengemas semuanya secara otomatis menjadi satu `gamedata.zip` (bisa langsung diimpor sekali ketuk oleh launcher, berisi `texdb/samp/` dengan Mipmap/alias huruf besar-kecil, `samp_extra/`, font open source, dan `main.scm` kosong bersih) |
