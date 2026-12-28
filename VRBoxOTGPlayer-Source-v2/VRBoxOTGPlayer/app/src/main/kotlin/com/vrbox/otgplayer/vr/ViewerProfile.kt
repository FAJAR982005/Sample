package com.vrbox.otgplayer.vr

/**
 * Profil optik headset, setara dengan "viewer profile" Google Cardboard yang dipakai YouTube VR.
 *
 * @property fovDeg batas setengah sudut pandang lensa untuk keempat sisi.
 * @property trayToLensMm jarak tepi bawah HP ke pusat lensa; null berarti HP dijepit di tengah.
 * @property verticalOffsetMm geseran tambahan pusat lensa ke atas (+) atau ke bawah (-).
 */
data class ViewerProfile(
    val screenToLensMm: Float,
    val interLensMm: Float,
    val k1: Float,
    val k2: Float,
    val fovDeg: Float,
    val trayToLensMm: Float? = null,
    val verticalOffsetMm: Float = 0f,
)

enum class ViewerPreset(
    val label: String,
    val description: String,
    val profile: ViewerProfile?,
    val correctsLens: Boolean = true,
) {
    /** Parameter resmi Cardboard V1 dari Cardboard SDK, viewer bawaan sebelum kode QR dipindai. */
    YOUTUBE(
        label = "YouTube VR",
        description = "Profil Cardboard V1, bentuk lensa mode VR YouTube",
        profile = ViewerProfile(42f, 60f, k1 = 0.441f, k2 = 0.156f, fovDeg = 40f, trayToLensMm = 35f),
    ),

    /** Parameter resmi Cardboard V2 (I/O 2015). */
    CARDBOARD_V2(
        label = "Cardboard V2",
        description = "Sudut pandang lebih lebar, untuk lensa besar",
        profile = ViewerProfile(39f, 64f, k1 = 0.34f, k2 = 0.55f, fovDeg = 60f, trayToLensMm = 35f),
    ),

    /** Hasil kalibrasi pemilik VR Box 2.0: https://teslaandi.wordpress.com/2016/01/22/ */
    VR_BOX(
        label = "VR Box 2.0",
        description = "Lensa VR Box, distorsi ringan dan gambar paling luas",
        profile = ViewerProfile(44f, 61f, k1 = 0.1f, k2 = 0.02f, fovDeg = 50f),
    ),
    CUSTOM(
        label = "Kustom",
        description = "Atur sendiri sampai garis lurus tampak lurus di headset",
        profile = null,
    ),
    FLAT(
        label = "Tanpa koreksi",
        description = "Dua layar datar, paling ringan untuk HP lama",
        profile = ViewerProfile(44f, 62f, k1 = 0f, k2 = 0f, fovDeg = 80f),
        correctsLens = false,
    ),
}
