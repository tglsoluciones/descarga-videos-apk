package com.tgl.descargavideos

import android.content.Context
import android.net.Uri
import android.text.format.Formatter
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Registro(
    val id: Long,
    val titulo: String,
    val enlace: String,
    val descripcion: String?,
    val archivos: List<Archivo>,
) {
    fun resumen(context: Context) = listOfNotNull(
        Enlaces.red(enlace)?.nombre,
        if (archivos.size > 1) "${archivos.size} archivos" else null,
        Formatter.formatShortFileSize(context, archivos.sumOf { it.bytes }),
    ).joinToString(" · ")
}

/** Lo descargado con la app, de lo más nuevo a lo más viejo. El id es la fecha en milisegundos. */
object Historial {
    private const val MAXIMO = 500

    private fun archivo(context: Context) = File(context.filesDir, "historial.json")

    @Synchronized
    fun leer(context: Context): List<Registro> {
        val f = archivo(context)
        if (!f.exists()) return emptyList()
        return runCatching {
            JSONArray(f.readText()).objetos().map { j ->
                Registro(
                    j.getLong("id"), j.getString("titulo"), j.getString("enlace"), j.texto("descripcion"),
                    j.getJSONArray("archivos").objetos().map(Archivo::de),
                )
            }
        }.onFailure { Log.w("DescargaVideos", "No se pudo leer el historial", it) }.getOrDefault(emptyList())
    }

    @Synchronized
    fun agregar(context: Context, titulo: String, enlace: String, descripcion: String?, archivos: List<Archivo>) {
        val nuevo = Registro(System.currentTimeMillis(), titulo, enlace, descripcion, archivos)
        guardar(context, (listOf(nuevo) + leer(context)).take(MAXIMO))
    }

    /** Borra los archivos del teléfono y la fila. Devuelve false si algún archivo no se dejó borrar. */
    @Synchronized
    fun borrar(context: Context, registro: Registro): Boolean {
        val bien = registro.archivos.map { a ->
            runCatching { context.contentResolver.delete(Uri.parse(a.uri), null, null) }
                .onFailure { Log.w("DescargaVideos", "No se pudo borrar ${a.uri}", it) }.isSuccess
        }.all { it }
        guardar(context, leer(context).filterNot { it.id == registro.id })
        return bien
    }

    private fun guardar(context: Context, lista: List<Registro>) {
        val texto = JSONArray().also { a ->
            lista.forEach {
                a.put(
                    JSONObject().put("id", it.id).put("titulo", it.titulo).put("enlace", it.enlace)
                        .put("descripcion", it.descripcion).put("archivos", it.archivos.aJson())
                )
            }
        }.toString()
        // Se escribe aparte y se renombra, para no perder la lista si el teléfono se apaga a medias.
        val f = archivo(context)
        val nuevo = File(f.path + ".nuevo")
        nuevo.writeText(texto)
        if (!nuevo.renameTo(f)) f.writeText(texto)
    }
}
