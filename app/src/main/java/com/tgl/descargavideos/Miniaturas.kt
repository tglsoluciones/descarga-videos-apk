package com.tgl.descargavideos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/** Carga las imágenes de los videos sin trabar la pantalla y recuerda las últimas. */
object Miniaturas {
    private val guardadas = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(clave: String, imagen: Bitmap) = imagen.byteCount
    }
    private val hilos = Executors.newFixedThreadPool(2)

    fun poner(vista: ImageView, archivo: Archivo) {
        val app = vista.context.applicationContext
        poner(vista, archivo.uri) { leer(app, archivo) }
    }

    /** La imagen que publica la red, para lo que todavía no termina de bajar. */
    fun poner(vista: ImageView, direccion: String, enlace: String) =
        poner(vista, direccion) { decodificar(Internet.bytes(direccion, enlace)) }

    fun quitar(vista: ImageView) {
        vista.tag = null
        vista.setImageDrawable(null)
    }

    fun decodificar(bytes: ByteArray): Bitmap? {
        val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medidas)
        val opciones = BitmapFactory.Options().apply { inSampleSize = maxOf(1, medidas.outWidth / 1000) }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opciones)
    }

    private fun poner(vista: ImageView, clave: String, leer: () -> Bitmap?) {
        // El avance redibuja la fila muchas veces por segundo.
        if (vista.tag == clave) return
        vista.tag = clave
        val lista = guardadas[clave]
        vista.setImageBitmap(lista)
        if (lista != null) return
        val principal = ContextCompat.getMainExecutor(vista.context)
        hilos.execute {
            val imagen = runCatching(leer).onFailure { Log.w("DescargaVideos", "Sin miniatura", it) }.getOrNull() ?: return@execute
            guardadas.put(clave, imagen)
            // La vista pudo pasar a otro video mientras se cargaba.
            principal.execute { if (vista.tag == clave) vista.setImageBitmap(imagen) }
        }
    }

    private fun leer(context: Context, archivo: Archivo): Bitmap? {
        val uri = Uri.parse(archivo.uri)
        return when {
            Build.VERSION.SDK_INT >= 29 -> context.contentResolver.loadThumbnail(uri, Size(640, 640), null)
            archivo.tipo == Tipo.FOTO -> context.contentResolver.openInputStream(uri).use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 })
            }
            archivo.tipo == Tipo.VIDEO -> MediaMetadataRetriever().run {
                try {
                    setDataSource(context, uri)
                    frameAtTime
                } finally {
                    release()
                }
            }
            else -> null
        }
    }
}
