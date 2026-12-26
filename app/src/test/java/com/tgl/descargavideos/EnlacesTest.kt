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
        assertEquals(listOf(b), Enlaces.buscarTodos("https://ejemplo.com/v $b"))
    }

    @Test fun rechazaOtrosSitios() {
        listOf(
            "https://ejemplo.com/video", "https://noinstagram.com/x", "https://instagram.com.malo.com/x",
            "https://netflix.com/title/1", "https://noesx.com/a", "hola", "",
        ).forEach { assertNull(it, Enlaces.buscar(it)) }
    }
}
