package com.tgl.descargavideos

import org.json.JSONArray
import org.json.JSONObject

data class Subtitulo(val codigo: String, val nombre: String, val automatico: Boolean)

/** Lo que se sabe de un enlace antes de bajarlo. */
data class Publicacion(
    val titulo: String,
    val autor: String?,
    val descripcion: String?,
    val miniatura: String?,
    val segundos: Double?,
    val videos: Int,
    val fotos: List<String>,
    val opciones: List<Opcion>,
    val subtitulos: List<Subtitulo>,
) {
    companion object {
        private val SIN_TITULO = Regex("""^\S+ (video|post|photo) #.*""", RegexOption.IGNORE_CASE)
        private const val MAX_SUBTITULOS = 12

        /** Interpreta el JSON de yt-dlp. Devuelve null si no hay ni videos ni fotos. */
        fun leer(datos: JSONObject, red: Red?): Publicacion? {
            val partes = datos.optJSONArray("entries")?.objetos() ?: listOf(datos)
            val videos = partes.filter { (it.optJSONArray("formats")?.length() ?: 0) > 0 }

            // X y TikTok: las fotos las agrega nuestro complemento de yt-dlp.
            val fotos = (listOf(datos) + partes).flatMap { it.optJSONArray("x_fotos")?.textos().orEmpty() } +
                // Instagram: una foto llega como una entrada sin formatos cuya miniatura es la imagen completa.
                if (red == Red.INSTAGRAM) (partes - videos.toSet()).mapNotNull { mejorMiniatura(it) } else emptyList()
            if (videos.isEmpty() && fotos.isEmpty()) return null

            // En un carrusel, las calidades del primer video sirven de guía para todos.
            val guia = videos.firstOrNull()
            val segundos = guia?.numero("duration")
            val descripcion = datos.texto("description") ?: partes.firstNotNullOfOrNull { it.texto("description") }
            val autor = listOf("uploader", "channel", "uploader_id")
                .firstNotNullOfOrNull { k -> datos.texto(k) ?: partes.firstOrNull()?.texto(k) }
            val titulo = datos.texto("title")?.takeUnless { SIN_TITULO.matches(it) }
                ?: descripcion?.lineSequence()?.firstOrNull { it.isNotBlank() }?.take(80)
                ?: "Publicación de ${autor ?: red?.nombre ?: "la red"}"

            return Publicacion(
                titulo = titulo,
                autor = autor,
                descripcion = descripcion,
                miniatura = guia?.let { it.texto("thumbnail") ?: mejorMiniatura(it) } ?: fotos.firstOrNull(),
                segundos = segundos,
                videos = videos.size,
                fotos = fotos.distinct(),
                opciones = guia?.getJSONArray("formats")?.objetos()?.map(::formato)
                    ?.let { Opciones.armar(it, segundos) }.orEmpty(),
                // Con varios videos no habría a cuál ponerle los subtítulos.
                subtitulos = if (videos.size == 1) subtitulos(guia!!) else emptyList(),
            )
        }

        private fun subtitulos(video: JSONObject): List<Subtitulo> {
            val propios = video.optJSONObject("subtitles")?.keys()?.asSequence()
                ?.filter { it != "live_chat" && it != "comments" }
                ?.map { Subtitulo(it, nombreIdioma(it), false) }?.toList().orEmpty()
            // YouTube ofrece más de cien traducciones automáticas; interesan el idioma original y el español.
            val automaticos = video.optJSONObject("automatic_captions")?.keys()?.asSequence()
                ?.filter { it.endsWith("-orig") || it == "es" }
                ?.map { Subtitulo(it, "${nombreIdioma(it.removeSuffix("-orig"))} (automáticos)", true) }?.toList().orEmpty()
            return (propios + automaticos)
                .sortedWith(compareBy({ !it.codigo.startsWith("es") && !it.codigo.startsWith("spa") }, { it.automatico }, { it.nombre }))
                .take(MAX_SUBTITULOS)
        }

        private fun nombreIdioma(codigo: String): String {
            // TikTok usa códigos como "spa-ES"; YouTube, como "es-419".
            val nombre = java.util.Locale.forLanguageTag(codigo).getDisplayName(java.util.Locale.forLanguageTag("es"))
            return nombre.ifBlank { codigo }.replaceFirstChar { it.uppercase() }
        }

        private fun mejorMiniatura(parte: JSONObject): String? =
            parte.optJSONArray("thumbnails")?.objetos()?.withIndex()
                // yt-dlp las ordena de peor a mejor; el ancho manda cuando se conoce.
                ?.maxWithOrNull(compareBy({ it.value.numero("width") ?: 0.0 }, { it.index }))?.value?.texto("url")
                ?: parte.texto("thumbnail")

        private fun formato(f: JSONObject) = Formato(
            alto = f.numero("height")?.toInt(),
            ancho = f.numero("width")?.toInt(),
            video = f.texto("vcodec"),
            audio = f.texto("acodec"),
            bytes = (f.numero("filesize") ?: f.numero("filesize_approx"))?.toLong(),
            kbps = f.numero("tbr"),
            nota = f.texto("format_note"),
        )
    }
}

fun JSONObject.texto(clave: String): String? = if (isNull(clave)) null else optString(clave).takeIf { it.isNotBlank() }
fun JSONObject.numero(clave: String): Double? = optDouble(clave).takeUnless { it.isNaN() || it <= 0 }
fun JSONArray.objetos(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
fun JSONArray.textos(): List<String> = (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }
