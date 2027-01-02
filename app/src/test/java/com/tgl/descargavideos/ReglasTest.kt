package com.tgl.descargavideos

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReglasTest {
    @Test fun laCompresionCabeEnWhatsapp() {
        for (s in listOf(5.0, 30.0, 60.0, 180.0, 300.0)) {
            val c = Compresion.para(s)
            assertTrue("$s", (c.videoKbps + c.audioKbps) * 1000 / 8 * s < Compresion.LIMITE)
        }
        assertEquals(720, Compresion.para(60.0).lineas)
        assertEquals(360, Compresion.para(1200.0).lineas)
        // 0,8 MB en 20 s son unos 320 kbps: no debe inflarse hasta el tope.
        assertEquals(416, Compresion.para(20.0, 800_000).videoKbps)
    }

    @Test fun losErroresSeEntienden() {
        assertTrue(Errores.esDeConexion("ERROR: [download] Got error: The read operation timed out"))
        assertFalse(Errores.esDeConexion("ERROR: [Instagram] x: Unable to download webpage: HTTP Error 429: Too Many Requests"))
        assertTrue("privada" in Errores.explicar("WARNING: otra cosa\nERROR: [facebook] 1: No video found. use --cookies-from-browser"))
        assertTrue("verificación" in Errores.explicar("ERROR: [youtube] a: Sign in to confirm you’re not a bot. Use --cookies-from-browser"))
        assertEquals(Errores.SIN_CONTENIDO, Errores.explicar("no video"))
        assertTrue("protege" in Errores.explicar("ERROR: [DRM] The requested site is known to use DRM protection. It will NOT be supported"))
        assertTrue("No encontré" in Errores.explicar("ERROR: Unsupported URL: https://ejemplo.com/"))
        assertTrue("bloquea" in Errores.explicar("ERROR: [generic] Got HTTP Error 403 caused by Cloudflare anti-bot challenge; try again"))
    }

    @Test fun elPedidoVaYVuelve() {
        val p = Pedido("https://x.com/a", Calidad.Hasta(720), false, Recorte(3, 9), "es")
        assertEquals(p, Pedido.de(JSONObject(p.aJson().toString())))
        val simple = Pedido("https://x.com/a", Calidad.Audio)
        assertEquals(simple, Pedido.de(JSONObject(simple.aJson().toString())))
    }

    @Test fun carruselDeInstagramConVideoYFotos() {
        val j = JSONObject(
            """{"title":"Post by a","uploader":"ana","entries":[
              {"id":"1","formats":[{"height":1280,"width":720,"vcodec":"avc1","acodec":"mp4a"}],"thumbnail":"https://t/1","description":"hola #a"},
              {"id":"2","formats":[],"thumbnails":[{"url":"https://f/chica","width":100},{"url":"https://f/grande","width":1080},{"url":"https://f/media","width":600}]}]}"""
        )
        val p = Publicacion.leer(j, Red.INSTAGRAM)!!
        assertEquals(1, p.videos)
        assertEquals(listOf("https://f/grande"), p.fotos)
        assertEquals("hola #a", p.descripcion)
        assertEquals("720", p.opciones.first().calidad.clave)
    }

    @Test fun soloFotosDeX() {
        val p = Publicacion.leer(JSONObject("""{"title":"twitter+fotos video #5","uploader":"NASA","formats":[],"x_fotos":["https://p/1","https://p/2"]}"""), Red.X)!!
        assertEquals(0, p.videos)
        assertEquals(2, p.fotos.size)
        assertEquals("Publicación de NASA", p.titulo)
        assertTrue(p.opciones.isEmpty())
        assertNull(Publicacion.leer(JSONObject("""{"title":"a","formats":[]}"""), Red.X))
    }

    @Test fun losSubtitulosEmpiezanPorEspanolYSinCienTraducciones() {
        val p = Publicacion.leer(
            JSONObject("""{"title":"a","formats":[{"height":10,"width":10}],"subtitles":{"en":[],"es-419":[],"live_chat":[]},"automatic_captions":{"en-orig":[],"es":[],"fr":[],"de":[]}}"""),
            Red.YOUTUBE,
        )!!
        assertEquals(listOf("es-419", "es", "en", "en-orig"), p.subtitulos.map { it.codigo })
    }

    @Test fun avisaSoloSiHayVersionMayorConApk() {
        fun aviso(version: String, apk: String) =
            JSONObject("""{"version":"$version","apk":"$apk","novedades":"novedades"}""")
        assertEquals("https://g/a.apk", VersionNueva.leer(aviso("1.10", "https://g/a.apk"), "1.9")?.url)
        assertNull(VersionNueva.leer(aviso("1.2", "https://g/a.apk"), "1.2"))
        assertNull(VersionNueva.leer(aviso("1.1", "https://g/a.apk"), "1.2"))
        assertNull(VersionNueva.leer(aviso("2.0", "https://g/notas.txt"), "1.2"))
        assertNull(VersionNueva.leer(aviso("2.0", "http://g/a.apk"), "1.2"))
    }
}
