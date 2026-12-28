package com.vrbox.otgplayer.ui

import java.util.Locale

/** Satu desimal dengan tanda plus atau minus. Nol ditulis "0.0", bukan "-0.0" yang berkedip saat sensor diam. */
fun signed(value: Float): String {
    val text = String.format(Locale.US, "%+.1f", value)
    return if (text.drop(1) == "0.0") "0.0" else text
}
