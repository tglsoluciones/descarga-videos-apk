package com.tgl.descargavideos

import org.json.JSONArray
import org.json.JSONObject

enum class Fase { ESPERA, EN_CURSO, LISTO, FALLO }
enum class Tipo(val mime: String) { VIDEO("video/*"), AUDIO("audio/*"), FOTO("image/*") }

/** Un archivo ya guardado en el teléfono. */
data class Archivo(val uri: String, val tipo: Tipo, val bytes: Long) {
    fun aJson(): JSONObject = JSONObject().put("uri", uri).put("tipo", tipo.name).put("bytes", bytes)

    companion object {
        fun de(j: JSONObject) = Archivo(j.getString("uri"), Tipo.valueOf(j.getString("tipo")), j.optLong("bytes"))
    }
}

data class Recorte(val inicio: Int, val fin: Int)

/** Lo que la persona pidió para un enlace. */
data class Pedido(
    val enlace: String,
    val calidad: Calidad,
    val conFotos: Boolean = true,
    val recorte: Recorte? = null,
    val subtitulo: String? = null,
) {
    fun aJson(): JSONObject = JSONObject()
        .put("enlace", enlace).put("calidad", calidad.clave).put("fotos", conFotos)
        .put("inicio", recorte?.inicio).put("fin", recorte?.fin).put("subtitulo", subtitulo)

    companion object {
        fun de(j: JSONObject) = Pedido(
            j.getString("enlace"), Calidad.deClave(j.optString("calidad")), j.optBoolean("fotos", true),
            if (j.has("fin")) Recorte(j.optInt("inicio"), j.getInt("fin")) else null, j.texto("subtitulo"),
        )
    }
}

/** Una fila de la cola: una descarga ([pedido]), una [conversion] del [original] o preparar el [original] para WhatsApp. */
data class Trabajo(
    val id: Long,
    val titulo: String,
    val pedido: Pedido? = null,
    val original: Archivo? = null,
    val conversion: Conversion? = null,
    val fase: Fase = Fase.ESPERA,
    val mensaje: String = "En espera",
    val porcentaje: Int? = null,
    val archivos: List<Archivo> = emptyList(),
    /** Dirección de la imagen que publica la red. */
    val miniatura: String? = null,
) {
    val paraWhatsapp get() = original != null && conversion == null
    val activo get() = fase == Fase.ESPERA || fase == Fase.EN_CURSO
}

/** Con varios archivos no se sabría cuál: se convierte desde el reproductor, que muestra uno a la vez. */
fun List<Archivo>.convertible(): Archivo? = singleOrNull()?.takeIf { it.tipo != Tipo.FOTO }

fun List<Archivo>.aJson(): JSONArray = JSONArray().also { a -> forEach { a.put(it.aJson()) } }
