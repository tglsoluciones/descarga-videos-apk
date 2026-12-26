package com.tgl.descargavideos

import android.content.Context
import android.util.Log
import org.json.JSONObject

/** Una versión de la app más nueva que la instalada, anunciada en el version.json del repositorio (BuildConfig.AVISO_URL). */
data class VersionNueva(val nombre: String, val url: String, val novedades: String?) {
    companion object {
        private const val UN_DIA = 24 * 60 * 60 * 1000L

        private fun ajustes(context: Context) = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)

        /** Revisión automática: como mucho una vez al día, y calla si no hay conexión. */
        fun buscar(context: Context): VersionNueva? {
            if (System.currentTimeMillis() - ajustes(context).getLong("version_revisada", 0) < UN_DIA) return null
            return try {
                revisar(context)
            } catch (e: Exception) {
                Log.w("DescargaVideos", "No se pudo revisar si hay versión nueva", e)
                null
            }
        }

        /** Revisa ahora mismo. Devuelve null si ya está la última y lanza una excepción si no se pudo revisar. */
        fun revisar(context: Context): VersionNueva? {
            val nueva = leer(JSONObject(String(Internet.bytes(BuildConfig.AVISO_URL))), BuildConfig.VERSION_NAME)
            ajustes(context).edit().putLong("version_revisada", System.currentTimeMillis()).apply()
            return nueva
        }

        /** Interpreta un version.json: {"version": "1.4", "apk": "https://…", "novedades": "…"}. */
        fun leer(aviso: JSONObject, instalada: String): VersionNueva? {
            val nombre = aviso.texto("version") ?: return null
            if (!esMayor(nombre, instalada)) return null
            val url = aviso.texto("apk")?.takeIf { it.startsWith("https://") && it.endsWith(".apk") } ?: return null
            return VersionNueva(nombre, url, aviso.texto("novedades"))
        }

        private fun esMayor(a: String, b: String): Boolean {
            val x = a.split('.').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = (x.getOrNull(i) ?: 0) - (y.getOrNull(i) ?: 0)
                if (d != 0) return d > 0
            }
            return false
        }
    }
}
