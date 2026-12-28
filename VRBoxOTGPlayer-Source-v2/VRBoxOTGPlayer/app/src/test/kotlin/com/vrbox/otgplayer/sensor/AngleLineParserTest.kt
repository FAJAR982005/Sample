package com.vrbox.otgplayer.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AngleLineParserTest {
    private val received = mutableListOf<HeadAngles>()
    private val parser = AngleLineParser(received::add)

    private fun feed(text: String) = text.toByteArray().let { parser.feed(it, it.size) }

    @Test
    fun `baris yang terpotong antar paket USB dirakit kembali`() {
        feed("x\n12.5,-3")
        feed("0.25,1")
        feed(".0\r\n1,2,3\n4,5")
        assertEquals(listOf(HeadAngles(12.5f, -30.25f, 1f), HeadAngles(1f, 2f, 3f)), received)
    }

    @Test
    fun `baris pertama dibuang karena bisa terpotong di tengah angka`() {
        feed("2.5,30,4\n12.5,30,4\n")
        assertEquals(listOf(HeadAngles(12.5f, 30f, 4f)), received)
    }

    @Test
    fun `log boot dan data rusak dilewati`() {
        feed("\nets Jun  8 2016 00:22:57\nrst:0x1 (POWERON_RESET)\nnan,1,2\n1,2\n1,2,3,4\n")
        feed("A".repeat(500) + "\n7,8,9\n")
        assertEquals(listOf(HeadAngles(7f, 8f, 9f)), received)
    }

    @Test
    fun `format selain tiga angka ditolak`() {
        assertNull(AngleLineParser.parse(""))
        assertNull(AngleLineParser.parse("a,b,c"))
        assertNull(AngleLineParser.parse("Infinity,0,0"))
    }
}
