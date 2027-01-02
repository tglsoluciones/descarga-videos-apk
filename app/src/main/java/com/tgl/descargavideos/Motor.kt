package com.tgl.descargavideos

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read

/** Envuelve yt-dlp: lo prepara, lo mantiene al día, averigua qué hay en un enlace y lo baja. */
object Motor {
    private const val UN_DIA = 24 * 60 * 60 * 1000L
    // Las direcciones de los videos vencen a las pocas horas.
    private const val VIGENCIA = 60 * 60 * 1000L

    // Descarta las versiones que TikTok marca como "watermarked".
    private const val LIMPIO = "[format_note!*=?watermarked]"
    const val FORMATO_VIDEO = "bv*$LIMPIO+ba/b$LIMPIO/bv*$LIMPIO"
    const val FORMATO_AUDIO = "ba[ext=m4a]/ba/b$LIMPIO"

    private val DE_VIDEO = setOf("mp4", "mov", "webm", "mkv", "m4v", "3gp", "avi", "flv", "ts")
    private val DE_AUDIO = setOf("m4a", "mp3", "aac", "opus", "ogg")

    private class Consulta(val publicacion: Publicacion, val json: File, val hora: Long)

    private val consultas = ConcurrentHashMap<String, Consulta>()
    // Mientras yt-dlp esté trabajando no se puede reemplazar su archivo.
    private val uso = ReentrantReadWriteLock()
    private var listo = false

    @Synchronized
    fun preparar(context: Context) {
        if (listo) return
        YoutubeDL.getInstance().init(context)
        FFmpeg.getInstance().init(context)
        copiarComplementos(context)
        listo = true
    }

    private fun complementos(context: Context) = File(context.noBackupFilesDir, "complementos")

    private fun copiarComplementos(context: Context) {
        val ruta = "fotos/yt_dlp_plugins/extractor"
        val carpeta = File(complementos(context), ruta).apply { mkdirs() }
        for (nombre in context.assets.list("plugins/$ruta").orEmpty()) {
            context.assets.open("plugins/$ruta/$nombre").use { e -> File(carpeta, nombre).outputStream().use { e.copyTo(it) } }
        }
    }

    /** Las redes cambian seguido y yt-dlp se corrige seguido. Devuelve true si se pudo consultar. */
    fun actualizar(context: Context, forzar: Boolean): Boolean {
        val datos = context.getSharedPreferences("motor", Context.MODE_PRIVATE)
        val ultima = datos.getLong("actualizado", 0)
        if (!forzar && System.currentTimeMillis() - ultima < UN_DIA) return false
        val candado = uso.writeLock()
        if (!candado.tryLock(if (forzar) 5 else 0, TimeUnit.SECONDS)) return false
        return try {
            YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)
            datos.edit().putLong("actualizado", System.currentTimeMillis()).apply()
            true
        } catch (e: YoutubeDLException) {
            false
        } finally {
            candado.unlock()
        }
    }

    /** Orden de preferencia de yt-dlp. "res:720" es 720p o, si no hay, la más cercana por debajo. */
    fun orden(enlace: String, calidad: Calidad): String = when {
        calidad is Calidad.Hasta -> "res:${calidad.lineas},vcodec:h264,acodec:aac"
        // Facebook no dice la resolución de su versión HD, y ordenando por resolución la perdería.
        Enlaces.red(enlace) == Red.FACEBOOK -> "vcodec:h264,res,acodec:aac"
        else -> "res,vcodec:h264,acodec:aac"
    }

    private fun pedidoBase(context: Context, inicio: YoutubeDLRequest, enlace: String) = inicio
        .addOption("--plugin-dirs", complementos(context).path)
        // Sin esto, un enlace de canal, perfil o lista bajaría todos sus videos.
        .addOption("--no-playlist")
        .addOption("--playlist-items", if (Enlaces.red(enlace)?.admiteVarios == true) "1:20" else "1")
        // Una transmisión en vivo no termina nunca.
        .addOption("--match-filter", "!is_live")
        // Una publicación de solo fotos no tiene formatos de video.
        .addOption("--ignore-no-formats-error")
        .addOption("--socket-timeout", 20)

    /** Averigua qué trae el enlace. Null si no hay nada para bajar. */
    fun consultar(context: Context, enlace: String, proceso: String): Publicacion? {
        vigente(enlace)?.let { return it.publicacion }
        val pedido = pedidoBase(context, YoutubeDLRequest(enlace), enlace).addOption("-J")
        val respuesta = uso.read { YoutubeDL.getInstance().execute(pedido, proceso, null) }
        val texto = respuesta.out.lineSequence().firstOrNull { it.startsWith("{") } ?: return null
        val publicacion = Publicacion.leer(JSONObject(texto), Enlaces.red(enlace))
            // Con --ignore-no-formats-error, "privado" o "pide iniciar sesión" llegan como aviso.
            ?: throw YoutubeDLException(respuesta.err.ifBlank { "no video" })

        val carpeta = File(context.cacheDir, "consultas").apply { mkdirs() }
        carpeta.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > VIGENCIA }.forEach { it.delete() }
        val archivo = File(carpeta, "${enlace.hashCode().toUInt()}.json")
        archivo.writeText(texto)
        consultas[enlace] = Consulta(publicacion, archivo, System.currentTimeMillis())
        return publicacion
    }

    private fun vigente(enlace: String) =
        consultas[enlace]?.takeIf { System.currentTimeMillis() - it.hora < VIGENCIA && it.json.exists() }

    fun olvidar(enlace: String) {
        consultas.remove(enlace)
    }

    /**
     * Baja lo que indica la última consulta del enlace. La carpeta no se vacía antes:
     * si quedó una descarga a medias, yt-dlp la continúa.
     */
    fun descargar(context: Context, pedido: Pedido, carpeta: File, proceso: String, avance: (Int) -> Unit): List<File> {
        carpeta.mkdirs()
        val consulta = vigente(pedido.enlace)
        val inicio = if (consulta != null) {
            YoutubeDLRequest(emptyList<String>()).addOption("--load-info-json", consulta.json.path)
        } else YoutubeDLRequest(pedido.enlace)

        // En un sitio cualquiera el nombre puede repetirse ("video", "index") o ser larguísimo.
        val otroSitio = Enlaces.red(pedido.enlace) == null
        val nombre = if (otroSitio) "%(id).80s_${pedido.enlace.hashCode().toUInt()}" else "%(id)s"
        val orden = pedidoBase(context, inicio, pedido.enlace)
            .addOption("-S", orden(pedido.enlace, pedido.calidad))
            .addOption("--continue")
            .addOption("--retries", 5)
            .addOption("--fragment-retries", 5)
            .addOption("--restrict-filenames")
            .addOption("--no-mtime")
            .addOption("-o", "${carpeta.path}/%(extractor_key)s_$nombre.%(ext)s")
        val audio = pedido.calidad == Calidad.Audio
        if (audio) orden.addOption("-f", FORMATO_AUDIO).addOption("-x").addOption("--audio-format", "m4a")
        // En otros sitios el enlace puede ser de una canción o un pódcast.
        else orden.addOption("-f", if (otroSitio) "$FORMATO_VIDEO/ba" else FORMATO_VIDEO).addOption("--merge-output-format", "mp4")
        if (pedido.subtitulo != null && !audio) {
            orden.addOption("--write-subs").addOption("--write-auto-subs").addOption("--sub-langs", pedido.subtitulo)
                .addOption("--sub-format", "srt/vtt/best").addOption("--convert-subs", "srt")
        }
        uso.read {
            YoutubeDL.getInstance().execute(orden, proceso) { porcentaje, _, _ -> avance(porcentaje.toInt()) }
        }
        fun de(tipos: Set<String>) = archivos(carpeta).filter { it.extension.lowercase() in tipos }
        return if (audio) de(DE_AUDIO) else de(DE_VIDEO).ifEmpty { if (otroSitio) de(DE_AUDIO) else emptyList() }
    }

    fun subtitulos(carpeta: File): File? = archivos(carpeta).firstOrNull { it.extension == "srt" }

    private fun archivos(carpeta: File) =
        carpeta.listFiles().orEmpty().filter { it.isFile && it.length() > 0 }.sortedBy { it.name }

    fun cancelar(proceso: String) {
        YoutubeDL.getInstance().destroyProcessById(proceso)
    }
}
