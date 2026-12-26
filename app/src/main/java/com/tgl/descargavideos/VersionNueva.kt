package com.tgl.descargavideos

import android.content.Context
import android.util.Log
import org.json.JSONObject

/** Una versión de la app más nueva que la instalada, publicada en los Releases de GitHub (BuildConfig.AVISO_URL). */
data class VersionNueva(val nombre: String, val url: String, val novedades: String?) {
    companion object {
        private const val UN_DIA = 24 * 60 * 60 * 1000L

        fun buscar(context: Context): VersionNueva? {
            val ajustes = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
            if (System.currentTimeMillis() - ajustes.getLong("version_revisada", 0) < UN_DIA) return null
            return try {
                val nueva = leer(JSONObject(String(Internet.bytes(BuildConfig.AVISO_URL))), BuildConfig.VERSION_NAME)
                ajustes.edit().putLong("version_revisada", System.currentTimeMillis()).apply()
                nueva
            } catch (e: Exception) {
                Log.w("DescargaVideos", "No se pudo revisar si hay versión nueva", e)
                null
            }
        }

        /** Interpreta un release de GitHub, con etiquetas como "v1.3". */
        fun leer(release: JSONObject, instalada: String): VersionNueva? {
            val nombre = release.texto("tag_name")?.removePrefix("v") ?: return null
            if (!esMayor(nombre, instalada)) return null
            val url = release.optJSONArray("assets")?.objetos()
                ?.firstNotNullOfOrNull { a -> a.texto("browser_download_url")?.takeIf { it.endsWith(".apk") } } ?: return null
            return VersionNueva(nombre, url, release.texto("body"))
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
