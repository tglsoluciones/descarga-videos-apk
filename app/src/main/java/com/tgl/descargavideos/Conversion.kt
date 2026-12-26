package com.tgl.descargavideos

enum class Salida(val nombre: String, val extension: String) {
    MP4("MP4", "mp4"), MP3("MP3", "mp3"), M4A("M4A", "m4a"), GIF("GIF", "gif");

    val esAudio get() = this == MP3 || this == M4A
}

enum class Mejora { NO, SUAVE, FUERTE }

/** Lo que hay que saber del original para ofrecer opciones con sentido. Las medidas son las que se ven en pantalla. */
data class Medio(
    val segundos: Double,
    val ancho: Int,
    val alto: Int,
    val conAudio: Boolean,
    /** Ya es un MP4 en H.264 con audio AAC: volver a hacerlo igual solo le quitaría calidad. */
    val yaEsMp4: Boolean = false,
    /** Los colores HDR se ven lavados si no se adaptan al pasar a un MP4 común. */
    val hdr: Boolean = false,
) {
    val esVideo get() = ancho > 0 && alto > 0
    val lineas get() = minOf(ancho, alto)
}

/** Lo que la persona eligió hacer con un video o un audio. */
data class Conversion(
    val salida: Salida,
    /** Medida del lado corto; null deja la original. */
    val lineas: Int? = null,
    val mejora: Mejora = Mejora.NO,
    val liviano: Boolean = false,
    val volumen: Boolean = false,
    /** De dónde se descargó el original; vacío si salió de la galería. */
    val enlace: String = "",
) {
    /** Para distinguirlo del original en las listas y en el nombre del archivo. */
    val etiqueta: String
        get() = if (salida != Salida.MP4) salida.nombre else listOfNotNull(
            lineas?.let { "${it}p" },
            if (mejora != Mejora.NO) "mejorado" else null,
            if (liviano) "liviano" else null,
        ).joinToString(" ").ifEmpty { if (volumen) "volumen parejo" else "MP4" }

    /** Falso cuando el resultado sería lo mismo que ya hay. */
    fun cambiaAlgo(m: Medio) = salida != Salida.MP4 || !m.yaEsMp4 || lineas != null || mejora != Mejora.NO || liviano || volumen

    fun segundos(m: Medio) = if (salida == Salida.GIF) minOf(m.segundos, GIF_SEGUNDOS.toDouble()) else m.segundos

    /**
     * Las órdenes para ffmpeg, en el orden en que van. El GIF necesita dos: primero elige los colores
     * y los deja en [paleta], porque hacerlo de una sola vez guarda todos los cuadros en la memoria.
     */
    fun ordenes(m: Medio, entrada: String, salidaEn: String, paleta: String): List<List<String>> = when (salida) {
        Salida.MP3 -> listOf(listOf("-i", entrada, "-map", "0:a:0", "-vn") + sonido() + listOf("-c:a", "libmp3lame", "-q:a", "2", salidaEn))
        Salida.M4A -> listOf(listOf("-i", entrada, "-map", "0:a:0", "-vn") + sonido() + AAC + salidaEn)
        Salida.GIF -> {
            val inicio = listOf("-t", "$GIF_SEGUNDOS", "-i", entrada)
            val cuadros = (color(m) + "fps=12" + "scale='min(480,iw)':-2:flags=lanczos").joinToString(",")
            listOf(
                inicio + listOf("-map", "0:v:0", "-vf", "$cuadros,palettegen=stats_mode=diff", "-frames:v", "1", "-update", "1", paleta),
                inicio + listOf(
                    "-i", paleta, "-lavfi", "[0:v:0]$cuadros[v];[v][1:v]paletteuse=dither=bayer:bayer_scale=3:diff_mode=rectangle",
                    "-loop", "0", salidaEn,
                ),
            )
        }
        Salida.MP4 -> listOf(
            listOf("-i", entrada, "-map", "0:v:0", "-map", "0:a:0?", "-vf", imagen(m).joinToString(",")) +
                listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", if (liviano) "28" else "20", "-pix_fmt", "yuv420p") +
                (if (m.conAudio) sonido() else emptyList()) + AAC + salidaEn
        )
    }

    private fun imagen(m: Medio): List<String> {
        val medida = when (lineas) {
            // H.264 no acepta medidas impares.
            null -> "scale=trunc(iw/2)*2:trunc(ih/2)*2"
            else -> "scale='if(gt(iw,ih),-2,$lineas)':'if(gt(iw,ih),$lineas,-2)':flags=lanczos"
        }
        // Primero se limpia, porque al agrandar o dar nitidez también crecerían los cuadritos y el ruido.
        return color(m) + when (mejora) {
            Mejora.NO -> listOf(medida)
            Mejora.SUAVE -> listOf("deblock=filter=weak:block=8", "hqdn3d=1.5:1.5:4:4", medida, "unsharp=5:5:0.5:5:5:0")
            Mejora.FUERTE -> listOf("deblock=filter=strong:block=8", "hqdn3d=3:2.5:6:6", medida, "unsharp=7:7:0.9:5:5:0", "gradfun=1.2:16")
        }
    }

    private fun color(m: Medio) = if (!m.hdr) listOf("format=yuv420p") else listOf(
        "zscale=t=linear:npl=100", "format=gbrpf32le", "zscale=p=bt709", "tonemap=hable:desat=0",
        "zscale=t=bt709:m=bt709:r=tv", "format=yuv420p",
    )

    // loudnorm entrega el audio a 192 kHz si no se le pide otra cosa.
    private fun sonido() = if (volumen) listOf("-af", "loudnorm=I=-14:TP=-1.5:LRA=11", "-ar", "48000") else emptyList()

    companion object {
        const val GIF_SEGUNDOS = 15
        private val MEDIDAS = listOf(1080, 720, 480)
        private val AAC = listOf("-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart")

        fun salidas(m: Medio): List<Salida> = when {
            !m.esVideo -> listOf(Salida.MP3, Salida.M4A)
            m.conAudio -> Salida.entries
            else -> listOf(Salida.MP4, Salida.GIF)
        }

        /** Las medidas distintas de la original. Agrandar más del triple solo daría un archivo pesado y borroso. */
        fun medidas(m: Medio) = MEDIDAS.filter { it != m.lineas && it <= m.lineas * 3 }
    }
}
