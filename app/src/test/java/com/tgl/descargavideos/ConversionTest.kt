package com.tgl.descargavideos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversionTest {
    private val vertical = Medio(60.0, 576, 1024, conAudio = true, yaEsMp4 = true)

    @Test fun ofreceSoloLoQueTieneSentido() {
        assertEquals(Salida.entries, Conversion.salidas(vertical))
        assertEquals(listOf(Salida.MP4, Salida.GIF), Conversion.salidas(vertical.copy(conAudio = false)))
        assertEquals(listOf(Salida.MP3, Salida.M4A), Conversion.salidas(Medio(200.0, 0, 0, conAudio = true)))
    }

    @Test fun lasMedidasDependenDelOriginal() {
        assertEquals(listOf(1080, 720, 480), Conversion.medidas(vertical))
        assertEquals(listOf(720, 480), Conversion.medidas(Medio(1.0, 1920, 1080, true)))
        assertEquals(listOf(720, 480), Conversion.medidas(Medio(1.0, 426, 240, true)))
    }

    @Test fun noRepiteUnMp4QueYaSirve() {
        assertFalse(Conversion(Salida.MP4).cambiaAlgo(vertical))
        assertTrue(Conversion(Salida.MP4).cambiaAlgo(vertical.copy(yaEsMp4 = false)))
        assertTrue(Conversion(Salida.MP4, mejora = Mejora.SUAVE).cambiaAlgo(vertical))
        assertTrue(Conversion(Salida.MP3).cambiaAlgo(vertical))
    }

    @Test fun etiquetas() {
        assertEquals("1080p mejorado", Conversion(Salida.MP4, 1080, Mejora.FUERTE).etiqueta)
        assertEquals("volumen parejo", Conversion(Salida.MP4, volumen = true).etiqueta)
        assertEquals("MP4", Conversion(Salida.MP4).etiqueta)
        assertEquals("GIF", Conversion(Salida.GIF).etiqueta)
    }

    @Test fun elGifSeCortaYElRestoNo() {
        assertEquals(15.0, Conversion(Salida.GIF).segundos(vertical), 0.0)
        assertEquals(60.0, Conversion(Salida.MP3).segundos(vertical), 0.0)
    }

    @Test fun nombresDeArchivo() {
        assertEquals("Cancion_del_nino_720p", nombreDeArchivo("¡Canción del niño! 🎵 720p"))
        assertEquals("video", nombreDeArchivo("🎵🎵"))
    }
}
