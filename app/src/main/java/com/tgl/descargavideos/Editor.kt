package com.tgl.descargavideos

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** Recorta, pega subtítulos y comprime con el ffmpeg que trae la app. */
object Editor {
    @Volatile private var proceso: Process? = null

    /** Recorta el video o el audio y, si hay subtítulos, los deja escritos sobre la imagen. */
    fun editar(
        context: Context, entrada: File, salida: File, recorte: Recorte?, subtitulos: File?,
        segundos: Double, avance: (Int) -> Unit
    ) {
        val soloAudio = salida.extension == "m4a"
        val orden = buildList {
            if (recorte != null) addAll(listOf("-ss", "${recorte.inicio}"))
            addAll(listOf("-i", entrada.path))
            if (recorte != null) addAll(listOf("-t", "${recorte.fin - recorte.inicio}"))
            if (soloAudio) add("-vn") else {
                if (subtitulos != null) {
                    // Al recortar, el video arranca en 0; los subtítulos siguen contando desde el original.
                    val desde = recorte?.inicio ?: 0
                    val filtro = "subtitles=f=${subtitulos.path}:fontsdir=/system/fonts:" +
                        "force_style='FontName=Roboto,FontSize=16,Outline=1,Shadow=0,MarginV=24'"
                    addAll(listOf("-vf", "setpts=PTS+$desde/TB,$filtro,setpts=PTS-$desde/TB"))
                }
                addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p"))
            }
            addAll(listOf("-c:a", "aac", "-b:a", "160k", "-movflags", "+faststart", salida.path))
        }
        correr(context, orden, recorte?.let { (it.fin - it.inicio).toDouble() } ?: segundos, avance)
    }

    fun comprimir(context: Context, entrada: File, salida: File, segundos: Double, avance: (Int) -> Unit) {
        val c = Compresion.para(segundos, entrada.length())
        val lado = c.lineas
        correr(
            context,
            listOf(
                "-i", entrada.path,
                // El lado corto baja a la medida elegida; nunca se agranda.
                "-vf", "scale='if(gt(iw,ih),-2,trunc(min(iw,$lado)/2)*2)':'if(gt(iw,ih),trunc(min(ih,$lado)/2)*2,-2)'",
                "-fpsmax", "30",
                "-c:v", "libx264", "-preset", "veryfast", "-pix_fmt", "yuv420p",
                "-b:v", "${c.videoKbps}k", "-maxrate", "${c.videoKbps * 5 / 4}k", "-bufsize", "${c.videoKbps * 2}k",
                "-c:a", "aac", "-b:a", "${c.audioKbps}k", "-ac", "2", "-movflags", "+faststart", salida.path,
            ),
            segundos, avance,
        )
    }

    fun convertir(
        context: Context, entrada: File, salida: File, medio: Medio, conversion: Conversion, avance: (Int) -> Unit
    ) {
        val paleta = File(salida.path + ".png")
        val ordenes = conversion.ordenes(medio, entrada.path, salida.path, paleta.path)
        val segundos = conversion.segundos(medio)
        try {
            ordenes.forEachIndexed { i, orden ->
                correr(context, orden, segundos) { avance((i * 100 + it) / ordenes.size) }
            }
        } finally {
            paleta.delete()
        }
    }

    /** WhatsApp ya acepta un MP4 en H.264 que no pase del tope; no hace falta tocarlo. */
    fun sirveParaWhatsapp(context: Context, archivo: Archivo): Boolean {
        if (archivo.tipo != Tipo.VIDEO) return true
        if (archivo.bytes > Compresion.LIMITE) return false
        return try {
            sonComunes(pistas(context, archivo))
        } catch (e: IOException) {
            false
        }
    }

    private fun pistas(context: Context, archivo: Archivo): List<MediaFormat> {
        val lector = MediaExtractor()
        try {
            lector.setDataSource(context, Uri.parse(archivo.uri), null)
            return (0 until lector.trackCount).map { lector.getTrackFormat(it) }
        } finally {
            lector.release()
        }
    }

    private fun sonComunes(pistas: List<MediaFormat>) = pistas.mapNotNull { it.getString(MediaFormat.KEY_MIME) }
        .all { it == MediaFormat.MIMETYPE_VIDEO_AVC || it == MediaFormat.MIMETYPE_AUDIO_AAC }

    /** Averigua qué trae un archivo guardado. Falla con IOException si ya no está o no se puede leer. */
    fun medio(context: Context, archivo: Archivo): Medio {
        val lector = MediaMetadataRetriever()
        try {
            lector.setDataSource(context, Uri.parse(archivo.uri))
            fun numero(clave: Int) = lector.extractMetadata(clave)?.toIntOrNull() ?: 0
            val esVideo = lector.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) != null
            val ancho = if (esVideo) numero(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) else 0
            val alto = if (esVideo) numero(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT) else 0
            val acostado = numero(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
            val pistas = pistas(context, archivo)
            val color = pistas.filter { it.containsKey(MediaFormat.KEY_COLOR_TRANSFER) }.map { it.getInteger(MediaFormat.KEY_COLOR_TRANSFER) }
            return Medio(
                segundos = numero(MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000.0,
                ancho = if (acostado) alto else ancho,
                alto = if (acostado) ancho else alto,
                conAudio = lector.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null,
                yaEsMp4 = lector.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) == "video/mp4" && sonComunes(pistas),
                hdr = color.any { it == MediaFormat.COLOR_TRANSFER_HLG || it == MediaFormat.COLOR_TRANSFER_ST2084 },
            )
        } catch (e: RuntimeException) {
            throw IOException("No se pudo leer ${archivo.uri}", e)
        } finally {
            lector.release()
        }
    }

    fun segundos(archivo: File): Double {
        val lector = MediaMetadataRetriever()
        return try {
            lector.setDataSource(archivo.path)
            (lector.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
        } catch (e: RuntimeException) {
            0.0
        } finally {
            lector.release()
        }
    }

    fun cancelar() {
        val p = proceso ?: return
        // Con un solo aviso ffmpeg primero intenta terminar el video, y eso puede tardar minutos. Al cuarto se cierra ya.
        thread(name = "cancelar") {
            var avisos = 0
            while (avisos++ < MAX_AVISOS && !termino(p)) {
                p.destroy()
                Thread.sleep(150)
            }
        }
    }

    /** Process.isAlive no existe antes de Android 8. */
    private fun termino(p: Process) = try {
        p.exitValue()
        true
    } catch (e: IllegalThreadStateException) {
        false
    }

    private fun correr(context: Context, orden: List<String>, segundos: Double, avance: (Int) -> Unit) {
        val paquetes = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val programa = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so").path
        val p = ProcessBuilder(
            listOf(programa, "-hide_banner", "-y", "-nostdin", "-nostats", "-loglevel", "error", "-progress", "pipe:1") + orden
        ).redirectErrorStream(true).apply {
            environment()["LD_LIBRARY_PATH"] = "$paquetes/ffmpeg/usr/lib:$paquetes/python/usr/lib"
            environment()["TMPDIR"] = context.cacheDir.path
            environment()["HOME"] = context.cacheDir.path
        }.start()
        proceso = p
        val errores = ArrayDeque<String>()
        try {
            p.inputStream.bufferedReader().forEachLine { linea ->
                val tiempo = linea.removePrefix("out_time_us=")
                if (tiempo != linea) {
                    val hecho = tiempo.toLongOrNull()
                    if (hecho != null && segundos > 0) avance((hecho / 10_000 / segundos).toInt().coerceIn(0, 100))
                } else if (!AVANCE.matches(linea)) {
                    errores.addLast(linea)
                    if (errores.size > 15) errores.removeFirst()
                }
            }
        } catch (e: IOException) {
            // Al cancelar se cierra la salida mientras se está leyendo.
            errores.addLast(e.message.orEmpty())
        }
        val codigo = p.waitFor()
        proceso = null
        if (codigo != 0) throw IOException("ffmpeg terminó con $codigo: ${errores.joinToString("\n")}")
    }

    private const val MAX_AVISOS = 20
    private val AVANCE = Regex("""^[a-z0-9_]+=.*""")
}
