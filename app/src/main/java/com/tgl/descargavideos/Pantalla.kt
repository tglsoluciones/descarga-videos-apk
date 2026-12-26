package com.tgl.descargavideos

import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding

/** Deja el contenido fuera de la barra de estado, la de navegación y el teclado. */
fun View.respetarBarras() = ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
    val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
    v.updatePadding(top = b.top, bottom = b.bottom)
    insets
}

fun reloj(segundos: Int): String {
    val h = segundos / 3600
    val m = segundos / 60 % 60
    val s = segundos % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
