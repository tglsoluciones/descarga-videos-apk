package com.tgl.descargavideos

import java.util.Locale

/** Lo que se le pide al motor. La clave se guarda en las preferencias y viaja en los intents. */
sealed interface Calidad {
    val clave: String

    data object Preguntar : Calidad { override val clave = "preguntar" }
    data object Maxima : Calidad { override val clave = "maxima" }
    data object Audio : Calidad { override val clave = "audio" }
    data class Hasta(val lineas: Int) : Calidad { override val clave get() = lineas.toString() }

    companion object {
        fun deClave(clave: String?): Calidad = when (clave) {
            null, Preguntar.clave -> Preguntar
            Maxima.clave -> Maxima
            Audio.clave -> Audio
            else -> clave.toIntOrNull()?.let(::Hasta) ?: Preguntar
        }
    }
}

/** Una versión del video, tal como la describe yt-dlp. */
data class Formato(
    val alto: Int?,
    val ancho: Int?,
    val video: String?,
    val audio: String?,
    val bytes: Long?,
    val kbps: Double?,
    val nota: String?,
) {
    // "1080p" se refiere al lado corto, también en los videos verticales.
    val lineas: Int? get() = if (alto != null && ancho != null) minOf(alto, ancho) else alto
    val soloAudio get() = video == "none"
    val sinAudio get() = audio == "none"
    val conMarca get() = nota?.contains("watermarked") == true
}

data class Opcion(val calidad: Calidad, val texto: String)

object Opciones {
    private const val MAXIMO = 8

    /** Arma la lista que ve la persona: solo calidades que el video de verdad tiene. */
    fun armar(formatos: List<Formato>, segundos: Double?): List<Opcion> {
        val utiles = formatos.filterNot { it.conMarca }
        val audio = utiles.filter { it.soloAudio }.maxByOrNull { it.kbps ?: 0.0 }
        val videos = utiles.filter { !it.soloAudio && (it.lineas ?: 0) > 0 }

        val porCalidad = videos.groupBy { it.lineas!! }.toSortedMap(reverseOrder())
        val lista = porCalidad.entries.take(MAXIMO).map { (lineas, versiones) ->
            // El mismo criterio que la descarga: H.264 si hay, y la de mejor calidad.
            val elegida = versiones.maxWith(
                compareBy({ it.video?.startsWith("avc") == true || it.video == "h264" }, { it.kbps ?: 0.0 })
            )
            val delVideo = elegida.peso(segundos)
            val delAudio = if (elegida.sinAudio) audio?.peso(segundos) ?: 0L else 0L
            Opcion(Calidad.Hasta(lineas), etiqueta("${lineas}p${apodo(lineas)}", delVideo?.plus(delAudio)))
        }.ifEmpty { listOf(Opcion(Calidad.Maxima, "Mejor calidad disponible")) }

        val hayAudio = audio != null || utiles.isEmpty() || utiles.any { !it.sinAudio }
        return if (hayAudio) lista + Opcion(Calidad.Audio, etiqueta("Solo audio", audio?.peso(segundos))) else lista
    }

    private fun Formato.peso(segundos: Double?): Long? =
        bytes ?: if (kbps != null && segundos != null) (kbps * 1000 / 8 * segundos).toLong() else null

    private fun apodo(lineas: Int) = when (lineas) {
        2160 -> " (4K)"
        1440 -> " (2K)"
        else -> ""
    }

    private fun etiqueta(nombre: String, bytes: Long?): String {
        if (bytes == null || bytes <= 0) return nombre
        val mb = bytes / 1_000_000.0
        val peso = when {
            mb >= 1000 -> String.format(Locale.US, "%.1f GB", mb / 1000)
            mb >= 10 -> String.format(Locale.US, "%.0f MB", mb)
            else -> String.format(Locale.US, "%.1f MB", mb)
        }
        return "$nombre · aprox. $peso"
    }
}
