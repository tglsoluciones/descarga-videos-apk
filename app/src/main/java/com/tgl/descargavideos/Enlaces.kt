package com.tgl.descargavideos

import java.net.URI

enum class Red(val nombre: String, vararg val dominios: String) {
    INSTAGRAM("Instagram", "instagram.com"),
    TIKTOK("TikTok", "tiktok.com"),
    FACEBOOK("Facebook", "facebook.com", "fb.watch", "fb.com"),
    X("X", "x.com", "twitter.com", "t.co"),
    YOUTUBE("YouTube", "youtube.com", "youtu.be");

    /** Una publicación de estas redes puede traer varios videos; en el resto se baja uno. */
    val admiteVarios get() = this == INSTAGRAM || this == X
}

object Enlaces {
    private val url = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

    fun red(enlace: String): Red? {
        val host = runCatching { URI(enlace).host }.getOrNull()?.lowercase() ?: return null
        return Red.entries.firstOrNull { red -> red.dominios.any { host == it || host.endsWith(".$it") } }
    }

    /** Todos los enlaces de las redes admitidas que haya en el texto, sin repetir. */
    fun buscarTodos(texto: String): List<String> {
        val conEsquema = if (texto.contains("://")) texto else "https://${texto.trim()}"
        // Al pegar varios seguidos a veces quedan sin espacio entre uno y otro.
        val separado = conEsquema.replace(Regex("""(?<=\S)(?=https?://)""", RegexOption.IGNORE_CASE), " ")
        return url.findAll(separado)
            .map { it.value.trimEnd('.', ',', ')', '!', ';') }
            .filter { red(it) != null }
            .distinct()
            .toList()
    }

    fun buscar(texto: String): String? = buscarTodos(texto).firstOrNull()
}
