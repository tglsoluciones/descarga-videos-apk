package com.tgl.descargavideos

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

/** Guarda lo descargado donde lo ven la galería y el reproductor, en una carpeta por red. */
object Galeria {
    private const val CARPETA = "DescargaVideos"

    private val MIME = mapOf(
        "mp4" to "video/mp4", "webm" to "video/webm", "mov" to "video/quicktime", "mkv" to "video/x-matroska",
        "m4v" to "video/x-m4v", "3gp" to "video/3gpp", "avi" to "video/x-msvideo", "flv" to "video/x-flv", "ts" to "video/mp2t",
        "m4a" to "audio/mp4", "mp3" to "audio/mpeg", "aac" to "audio/aac", "opus" to "audio/ogg", "ogg" to "audio/ogg",
        "jpg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "heic" to "image/heic",
        "gif" to "image/gif",
    )

    fun guardar(context: Context, archivo: File, red: Red?): Archivo {
        val mime = MIME[archivo.extension.lowercase()] ?: "video/mp4"
        val tipo = when (mime.substringBefore('/')) {
            "audio" -> Tipo.AUDIO
            "image" -> Tipo.FOTO
            else -> Tipo.VIDEO
        }
        val base = when (tipo) {
            Tipo.VIDEO -> Environment.DIRECTORY_MOVIES
            Tipo.AUDIO -> Environment.DIRECTORY_MUSIC
            Tipo.FOTO -> Environment.DIRECTORY_PICTURES
        }
        val carpeta = listOfNotNull(CARPETA, red?.nombre).joinToString("/")
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) guardarNuevo(context, archivo, tipo, mime, "$base/$carpeta")
        else guardarAntiguo(context, archivo, mime, base, carpeta)
        return Archivo(uri.toString(), tipo, archivo.length())
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun guardarNuevo(context: Context, archivo: File, tipo: Tipo, mime: String, ruta: String): Uri {
        val resolver = context.contentResolver
        val datos = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, archivo.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, ruta)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val volumen = MediaStore.VOLUME_EXTERNAL_PRIMARY
        val coleccion = when (tipo) {
            Tipo.VIDEO -> MediaStore.Video.Media.getContentUri(volumen)
            Tipo.AUDIO -> MediaStore.Audio.Media.getContentUri(volumen)
            Tipo.FOTO -> MediaStore.Images.Media.getContentUri(volumen)
        }
        val uri = resolver.insert(coleccion, datos) ?: throw IOException("El teléfono no aceptó el archivo")
        try {
            val salida = resolver.openOutputStream(uri) ?: throw IOException("No se pudo escribir el archivo")
            salida.use { s -> archivo.inputStream().use { it.copyTo(s) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    @Suppress("DEPRECATION")
    private fun guardarAntiguo(context: Context, archivo: File, mime: String, base: String, carpeta: String): Uri {
        val destino = File(File(Environment.getExternalStoragePublicDirectory(base), carpeta), archivo.name)
        destino.parentFile?.mkdirs()
        archivo.copyTo(destino, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(destino.path), arrayOf(mime), null)
        return paraCompartir(context, destino)
    }

    fun paraCompartir(context: Context, archivo: File): Uri =
        FileProvider.getUriForFile(context, "com.tgl.descargavideos.archivos", archivo)
}
