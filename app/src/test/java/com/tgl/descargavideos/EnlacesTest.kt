package com.tgl.descargavideos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnlacesTest {
    @Test fun sacaElEnlaceDelTextoCompartido() {
        assertEquals("https://vm.tiktok.com/ZM8abc/", Enlaces.buscar("Mira este video https://vm.tiktok.com/ZM8abc/ jaja"))
        assertEquals("https://www.instagram.com/reel/Cx1/?igsh=ab", Enlaces.buscar("https://www.instagram.com/reel/Cx1/?igsh=ab"))
        assertEquals("https://fb.watch/abc/", Enlaces.buscar("Ve esto: https://fb.watch/abc/."))
        assertEquals("https://www.facebook.com/share/r/1a/", Enlaces.buscar("www.facebook.com/share/r/1a/"))
    }

    @Test fun reconoceCadaRed() {
        assertEquals(Red.X, Enlaces.red("https://x.com/SpaceX/status/123?s=20"))
        assertEquals(Red.X, Enlaces.red("https://twitter.com/a/status/1"))
        assertEquals(Red.YOUTUBE, Enlaces.red("https://youtu.be/abc?si=1"))
        assertEquals(Red.YOUTUBE, Enlaces.red("https://m.youtube.com/shorts/abc"))
        assertEquals(Red.TIKTOK, Enlaces.red("https://vm.tiktok.com/a"))
    }

    @Test fun juntaVariosSinRepetir() {
        val a = "https://x.com/a/status/1"
        val b = "https://youtu.be/b"
        assertEquals(listOf(a, b), Enlaces.buscarTodos("$a\n$b y $a"))
        assertEquals(listOf(a, b), Enlaces.buscarTodos("$a$b"))
        val c = "https://ejemplo.com/v"
        assertEquals(listOf(c, b), Enlaces.buscarTodos("$c $b"))
    }

    @Test fun aceptaCualquierSitio() {
        listOf(
            "https://vimeo.com/76979871", "http://ejemplo.com:8080/a.mp4", "https://ejemplo.com/v?a=1|2",
            "https://www.threads.com/share/QEXB7LfY5", "https://español.es/año",
        ).forEach { assertEquals(it, Enlaces.buscar(it)) }
        assertEquals("https://vimeo.com/76979871", Enlaces.buscar("vimeo.com/76979871"))
    }

    @Test fun nombraElSitio() {
        assertEquals(Red.THREADS, Enlaces.red("https://www.threads.com/share/QEXB7LfY5"))
        assertEquals("Threads", Enlaces.sitio("https://threads.net/t/a"))
        assertEquals("vimeo.com", Enlaces.sitio("https://www.vimeo.com/1"))
        listOf("https://noinstagram.com/x", "https://instagram.com.malo.com/x", "https://instagram.com@malo.com/x", "https://noesx.com/a")
            .forEach { assertNull(it, Enlaces.red(it)) }
    }

    @Test fun rechazaLoQueNoEsEnlace() {
        listOf("hola", "", "https://hola", "https://192.168.0.1/x", "http://localhost/x", "Listo.Gracias por todo", "listo.gracias")
            .forEach { assertNull(it, Enlaces.buscar(it)) }
    }
}
