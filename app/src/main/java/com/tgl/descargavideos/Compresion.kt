package com.tgl.descargavideos

/** Cómo reducir un video para que WhatsApp lo acepte sin volver a comprimirlo. */
data class Compresion(val lineas: Int, val videoKbps: Int, val audioKbps: Int) {
    companion object {
        /** El tope con el que WhatsApp siempre acepta un video en el chat. */
        const val LIMITE = 16_000_000L
        private const val MINIMO_KBPS = 250
        private const val MAXIMO_KBPS = 2500

        fun para(segundos: Double, bytes: Long = Long.MAX_VALUE): Compresion {
            val audio = if (segundos > 240) 64 else 96
            // Se deja un margen del 7 % porque el resultado nunca sale exacto.
            val total = LIMITE * 8 * 0.93 / 1000 / segundos.coerceAtLeast(1.0)
            // Un video muy largo no cabe sin quedar ilegible: se respeta un mínimo aunque pase del tope.
            // Tampoco tiene sentido gastar mucho más de lo que pesaba el original.
            val original = bytes / 1000.0 * 8 / segundos.coerceAtLeast(1.0) * 1.3
            val video = minOf(total - audio, original).toInt().coerceIn(MINIMO_KBPS, MAXIMO_KBPS)
            // La medida depende de lo que cabe, no de lo liviano que fuera el original.
            val cabe = total - audio
            val lineas = when {
                cabe >= 1200 -> 720
                cabe >= 550 -> 480
                else -> 360
            }
            return Compresion(lineas, video, audio)
        }
    }
}
