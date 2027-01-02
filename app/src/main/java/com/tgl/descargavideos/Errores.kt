package com.tgl.descargavideos

import java.io.FileNotFoundException

/** Traduce los errores de yt-dlp a algo que se entienda. */
object Errores {
    const val SIN_CONEXION = "No hay conexión a internet o está muy lenta."
    const val SIN_CONTENIDO = "No encontré un video ni fotos para bajar. Las transmisiones en vivo no se pueden descargar."

    fun explicar(error: String): String {
        // yt-dlp mezcla avisos y errores; si hay errores, solo cuentan ellos.
        val e = error.lines().filter { it.startsWith("ERROR") }.joinToString("\n").ifEmpty { error }.lowercase()
        return when {
            esDeConexion(e) -> SIN_CONEXION
            "drm protect" in e -> "Ese sitio protege sus videos contra copia (como Netflix o Disney+) y no se pueden descargar."
            "used for piracy" in e -> "El motor de descargas no admite ese sitio."
            "error 429" in e || "too many requests" in e || "rate-limit" in e ->
                "La red está limitando las descargas. Espera unos minutos y prueba de nuevo."
            "ip address is blocked" in e -> "La red no deja ver este video desde tu conexión."
            "not a bot" in e -> "YouTube está pidiendo verificación a tu conexión. Prueba con otra red o más tarde."
            "confirm your age" in e || "age-restricted" in e -> "El video tiene restricción de edad y pide iniciar sesión."
            "log in" in e || "login" in e || "cookies-from-browser" in e || "private" in e || "empty media response" in e ->
                "La publicación es privada o la red pide iniciar sesión para verla."
            "error 404" in e || "not available in your" in e || "unavailable" in e || "removed" in e || "suspended" in e ->
                "La publicación ya no existe o no está disponible en tu país."
            "watermark" in e -> "Este video no está disponible sin marca de agua."
            "no space" in e || "enospc" in e -> "No queda espacio en el teléfono."
            "unsupported url" in e -> "No encontré un video en esa página. Abre el video y copia su propio enlace."
            "anti-bot" in e || "impersonat" in e || "error 403" in e -> "Ese sitio bloquea las descargas desde apps."
            "no video" in e || "requested format" in e -> SIN_CONTENIDO
            else -> "No se pudo descargar. La red pudo haber cambiado algo; prueba de nuevo más tarde."
        }
    }

    /** Al convertir, comprimir o mejorar algo que ya está en el teléfono. */
    fun explicarEdicion(error: Exception): String {
        val e = error.message.orEmpty().lowercase()
        return when {
            "no space" in e || "enospc" in e -> "No queda espacio en el teléfono."
            error is FileNotFoundException || error is SecurityException -> "El archivo original ya no está o Android no deja leerlo."
            else -> "No se pudo convertir. Puede que el archivo esté dañado o use un formato raro."
        }
    }

    fun esDeConexion(error: String): Boolean {
        val e = error.lowercase()
        return listOf(
            "unable to resolve host", "name resolution", "no address associated", "timed out", "timeout",
            "network is unreachable", "connection reset", "connection aborted", "connection refused",
            "connection broken", "software caused connection abort", "failed to connect", "incompleteread",
            "remote end closed",
        ).any { it in e }
    }
}
