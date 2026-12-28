# VRBox OTG Player

Pemutar video 360° untuk HP tanpa gyroscope di headset VR Box. Arah kepala dibaca dari ESP32 + MPU-6050
lewat USB OTG, dan otomatis pindah ke sensor HP bila kabel dilepas.

100% Kotlin, Jetpack Compose, Material 3, Media3 ExoPlayer, OpenGL ES 2.0. Android 7.0 (API 24) ke atas.

## Build

Buka folder ini di Android Studio, atau dari terminal (butuh JDK 17 dan Android SDK 36):

    ./gradlew :app:assembleRelease
    ./gradlew :app:testDebugUnitTest

APK release ditandatangani dengan debug key komputer yang mem-build. Bila di HP sudah terpasang APK dari komputer
lain, hapus dulu aplikasinya. Ganti `signingConfig` di `app/build.gradle.kts` sebelum menerbitkan ke Play Store.

## Data dari ESP32

Serial 115200 baud, 8N1, satu baris per sampel, dalam derajat:

    pitch,yaw,roll\n
    -3.20,87.55,1.04

- Pitch positif = mendongak, yaw positif = menoleh ke kanan, roll positif = miring ke kanan. Bila arahnya
  terbalik, nyalakan Invert Pitch, Yaw, atau Roll di Pengaturan.
- Baris yang bukan tiga angka (misalnya pesan boot ESP32) diabaikan.
- Kirim 50 sampai 100 baris per detik. Bila tidak ada data selama 1 detik, aplikasi pindah ke sensor HP.
- Pasang headset, hadapkan ke depan, lalu ketuk **Kalibrasi / Recenter** untuk menolkan kemiringan pemasangan sensor.

## Pemilihan sensor

1. **USB OTG ESP32**: CP2102 atau perangkat serial lain dengan Bulk IN/OUT.
2. **Gyroscope Bawaan**: Rotation Vector, atau gyroscope + accelerometer.
3. **Virtual Gyroscope**: accelerometer + magnetometer. Tanpa magnetometer, yaw diatur dengan menggeser jari.

## Profil lensa

| Profil | Kegunaan |
| --- | --- |
| YouTube VR | Parameter Google Cardboard V1, bentuk layar sama dengan mode VR YouTube |
| Cardboard V2 | Sudut pandang lebih lebar |
| VR Box 2.0 | Distorsi ringan, gambar memenuhi layar |
| Kustom | Jarak lensa, distorsi, FOV, dan posisi vertikal diatur sendiri |
| Tanpa koreksi | Dua layar datar, untuk HP lama |

## Struktur kode

- `sensor/`: `SmartVrSensorManager` (pemilih sumber), `UsbOtgSerial` (driver CP210x), filter, dan kuaternion
- `vr/`: renderer OpenGL, bola 360°, dan geometri lensa
- `ui/`: Home, Pengaturan, dan Player
- `data/`: penyimpanan pengaturan

Font B612 berlisensi OFL, lihat `licenses/`. Ikon dari Material Icons (Apache 2.0).
