package com.vrbox.otgplayer.sensor

/**
 * Merakit potongan byte dari USB menjadi baris "pitch,yaw,roll\n" lalu mengurai ketiga angkanya.
 *
 * Satu paket USB bisa berisi setengah baris atau beberapa baris sekaligus. Baris yang tidak sesuai
 * format (misalnya log boot ESP32) dilewati tanpa menghentikan pembacaan.
 */
class AngleLineParser(private val onAngles: (HeadAngles) -> Unit) {
    private val line = ByteArray(MAX_LINE)
    private var length = 0

    // Baris pertama hampir pasti terpotong karena koneksi dibuka di tengah aliran data.
    private var skipping = true

    fun feed(data: ByteArray, count: Int) {
        for (i in 0 until count) {
            val b = data[i]
            when {
                b == NEWLINE -> {
                    if (!skipping) parse(String(line, 0, length, Charsets.US_ASCII))?.let(onAngles)
                    skipping = false
                    length = 0
                }
                skipping -> Unit
                length == MAX_LINE -> skipping = true
                else -> line[length++] = b
            }
        }
    }

    companion object {
        private const val MAX_LINE = 96
        private const val NEWLINE = '\n'.code.toByte()

        fun parse(text: String): HeadAngles? {
            val parts = text.trim().split(',')
            if (parts.size != 3) return null
            val pitch = parts[0].trim().toFloatOrNull()?.takeIf(Float::isFinite) ?: return null
            val yaw = parts[1].trim().toFloatOrNull()?.takeIf(Float::isFinite) ?: return null
            val roll = parts[2].trim().toFloatOrNull()?.takeIf(Float::isFinite) ?: return null
            return HeadAngles(pitch, yaw, roll)
        }
    }
}
