package com.tgl.descargavideos

enum class Red(val nombre: String, vararg val dominios: String) {
    INSTAGRAM("Instagram", "instagram.com"),
    TIKTOK("TikTok", "tiktok.com"),
    FACEBOOK("Facebook", "facebook.com", "fb.watch", "fb.com"),
    X("X", "x.com", "twitter.com", "t.co"),
    YOUTUBE("YouTube", "youtube.com", "youtu.be"),
    THREADS("Threads", "threads.com", "threads.net");

    /** Una publicación de estas redes puede traer varios videos; en el resto se baja uno. */
    val admiteVarios get() = this == INSTAGRAM || this == X || this == THREADS
}

/** Reconoce enlaces de cualquier página. Los de una [Red] conocida además reciben trato especial. */
object Enlaces {
    private val url = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)

    // Algo como "ejemplo.com"; deja fuera "https://hola" y las direcciones de la red de la casa.
    private val dominio = Regex("""([\p{L}\d_-]+\.)+[\p{L}][\p{L}\d-]+""")

    private fun host(enlace: String): String? {
        // URI rechaza caracteres que los navegadores sí aceptan, como "|" o una ñ: solo importa el comienzo.
        val sitio = enlace.substringAfter("://", "").takeWhile { it !in "/?#" }.substringAfterLast('@').substringBefore(':')
        return sitio.lowercase().takeIf { dominio.matches(it) }
    }

    /** Null si el sitio no es una de las redes conocidas. */
    fun red(enlace: String): Red? {
        val host = host(enlace) ?: return null
        return Red.entries.firstOrNull { red -> red.dominios.any { host == it || host.endsWith(".$it") } }
    }

    /** Cómo llamar al sitio delante de la persona: "Instagram", "vimeo.com". */
    fun sitio(enlace: String): String? = red(enlace)?.nombre ?: host(enlace)?.removePrefix("www.")

    /** Todos los enlaces que haya en el texto, sin repetir. */
    fun buscarTodos(texto: String): List<String> {
        val conEsquema = if (texto.contains("://")) texto else sinEsquema(texto.trim())
        // Al pegar varios seguidos a veces quedan sin espacio entre uno y otro.
        val separado = conEsquema.replace(Regex("""(?<=\S)(?=https?://)""", RegexOption.IGNORE_CASE), " ")
        return url.findAll(separado)
            .map { it.value.trimEnd('.', ',', ')', '!', ';') }
            .filter { host(it) != null }
            .distinct()
            .toList()
    }

    /** "vimeo.com/123" es un enlace; "listo.gracias" es una frase mal puntuada. */
    private fun sinEsquema(texto: String): String {
        val enlace = "https://$texto"
        return if (red(enlace.takeWhile { !it.isWhitespace() }) != null || ('/' in texto && texto.none { it.isWhitespace() })) enlace else ""
    }

    fun buscar(texto: String): String? = buscarTodos(texto).firstOrNull()
}
