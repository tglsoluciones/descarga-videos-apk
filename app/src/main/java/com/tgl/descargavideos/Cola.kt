package com.tgl.descargavideos

import android.content.Context
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Las descargas pendientes, en curso y recién terminadas. Sobrevive a que Android cierre la app. */
object Cola {
    private val vivo = MutableLiveData<List<Trabajo>>(emptyList())
    private var trabajos = listOf<Trabajo>()
    private var siguienteId = System.currentTimeMillis()
    private var archivo: File? = null

    val lista: LiveData<List<Trabajo>> get() = vivo

    /** Recupera lo que quedó a medias la última vez. */
    @Synchronized
    fun abrir(context: Context) {
        if (archivo != null) return
        val f = File(context.filesDir, "cola.json").also { archivo = it }
        if (!f.exists()) return
        val pendientes = runCatching {
            JSONArray(f.readText()).objetos().map {
                Trabajo(
                    siguienteId++, it.getString("titulo"), Pedido.de(it.getJSONObject("pedido")),
                    fase = Fase.FALLO, mensaje = "La descarga quedó a medias. Toca Reintentar para seguir.",
                )
            }
        }.onFailure { Log.w("DescargaVideos", "No se pudo leer la cola", it) }.getOrDefault(emptyList())
        if (pendientes.isNotEmpty()) publicar(trabajos + pendientes)
    }

    @Synchronized
    fun agregar(pedido: Pedido, titulo: String = pedido.enlace.substringAfter("://")) {
        publicar(trabajos + Trabajo(siguienteId++, titulo, pedido))
    }

    @Synchronized
    fun agregarWhatsapp(original: Archivo, titulo: String) {
        publicar(trabajos + Trabajo(siguienteId++, titulo, original = original))
    }

    @Synchronized
    fun agregarConversion(original: Archivo, titulo: String, conversion: Conversion) {
        publicar(trabajos + Trabajo(siguienteId++, titulo, original = original, conversion = conversion))
    }

    @Synchronized
    fun siguiente(): Trabajo? = trabajos.firstOrNull { it.fase == Fase.ESPERA }

    @Synchronized
    fun buscar(id: Long): Trabajo? = trabajos.firstOrNull { it.id == id }

    @Synchronized
    fun cambiar(id: Long, cambio: (Trabajo) -> Trabajo) = publicar(trabajos.map { if (it.id == id) cambio(it) else it })

    @Synchronized
    fun quitar(id: Long) = publicar(trabajos.filterNot { it.id == id })

    private fun publicar(nuevos: List<Trabajo>) {
        val antes = porGuardar(trabajos)
        trabajos = nuevos
        vivo.postValue(nuevos)
        val ahora = porGuardar(nuevos)
        // El avance cambia muchas veces por segundo; solo se escribe si cambió lo pendiente.
        if (ahora != antes) archivo?.let { f ->
            runCatching {
                f.writeText(JSONArray().also { a ->
                    ahora.forEach { (titulo, pedido) -> a.put(JSONObject().put("titulo", titulo).put("pedido", pedido.aJson())) }
                }.toString())
            }.onFailure { Log.w("DescargaVideos", "No se pudo guardar la cola", it) }
        }
    }

    private fun porGuardar(lista: List<Trabajo>) =
        lista.filter { it.fase != Fase.LISTO }.mapNotNull { t -> t.pedido?.let { t.titulo to it } }
}
