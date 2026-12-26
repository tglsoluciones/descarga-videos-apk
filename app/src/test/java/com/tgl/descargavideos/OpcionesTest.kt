package com.tgl.descargavideos

import org.junit.Assert.assertEquals
import org.junit.Test

class OpcionesTest {
    private fun f(alto: Int?, ancho: Int?, video: String?, audio: String?, bytes: Long? = null, kbps: Double? = null, nota: String? = null) =
        Formato(alto, ancho, video, audio, bytes, kbps, nota)

    @Test fun youtubeSumaElAudioYOrdenaDeMayorAMenor() {
        val r = Opciones.armar(
            listOf(
                f(null, null, "none", "mp4a.40.2", 3_400_000, 129.0),
                f(1080, 1920, "avc1.640028", "none", 80_900_000, 3038.0),
                f(1080, 1920, "vp9", "none", 30_800_000, 1158.0),
                f(2160, 3840, "vp9", "none", 358_600_000, 13466.0),
            ), 213.0
        )
        assertEquals(listOf("2160p (4K) · aprox. 362 MB", "1080p · aprox. 84 MB", "Solo audio · aprox. 3.4 MB"), r.map { it.texto })
        assertEquals(listOf("2160", "1080", "audio"), r.map { it.calidad.clave })
    }

    @Test fun tiktokVerticalSinLaVersionConMarca() {
        val r = Opciones.armar(
            listOf(f(1920, 1080, "h264", "aac", nota = "watermarked"), f(1024, 576, "h264", "aac", 658_136)), null
        )
        assertEquals(listOf("576p · aprox. 0.7 MB", "Solo audio"), r.map { it.texto })
    }

    @Test fun sinResolucionOfreceLaMejor() {
        assertEquals(listOf("maxima", "audio"), Opciones.armar(listOf(f(null, null, null, null)), null).map { it.calidad.clave })
    }

    @Test fun videoMudoNoOfreceAudio() {
        assertEquals(listOf("640"), Opciones.armar(listOf(f(640, 640, "avc1", "none")), null).map { it.calidad.clave })
    }

    @Test fun lasClavesVanYVuelven() {
        listOf(Calidad.Preguntar, Calidad.Maxima, Calidad.Audio, Calidad.Hasta(720)).forEach {
            assertEquals(it, Calidad.deClave(it.clave))
        }
        assertEquals(Calidad.Preguntar, Calidad.deClave("raro"))
    }
}
