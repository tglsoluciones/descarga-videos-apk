package com.tgl.descargavideos

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object Internet {
    private const val NAVEGADOR =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun hay(context: Context): Boolean {
        val c = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val red = c.getNetworkCapabilities(c.activeNetwork) ?: return false
        return red.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun bytes(direccion: String, origen: String? = null): ByteArray = conectar(direccion, origen) { it.inputStream.readBytes() }

    /** Baja una foto y le pone la extensión según lo que contestó el servidor. */
    fun foto(direccion: String, origen: String, carpeta: File, nombre: String): File =
        conectar(direccion, origen) { c ->
            val extension = when (c.contentType?.substringBefore(';')?.trim()) {
                "image/webp" -> "webp"
                "image/png" -> "png"
                "image/heic" -> "heic"
                else -> "jpg"
            }
            val destino = File(carpeta, "$nombre.$extension")
            destino.outputStream().use { s -> c.inputStream.use { it.copyTo(s) } }
            destino
        }

    private fun <T> conectar(direccion: String, origen: String?, leer: (HttpURLConnection) -> T): T {
        val c = URL(direccion).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", NAVEGADOR)
        if (origen != null) c.setRequestProperty("Referer", origen)
        try {
            if (c.responseCode !in 200..299) throw IOException("HTTP Error ${c.responseCode}")
            return leer(c)
        } finally {
            c.disconnect()
        }
    }
}
