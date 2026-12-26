package com.tgl.descargavideos

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.File
import java.io.IOException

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

    /** WhatsApp ya acepta un MP4 en H.264 que no pase del tope; no hace falta tocarlo. */
    fun sirveParaWhatsapp(context: Context, archivo: Archivo): Boolean {
        if (archivo.tipo != Tipo.VIDEO) return true
        if (archivo.bytes > Compresion.LIMITE) return false
        val lector = MediaExtractor()
        return try {
            lector.setDataSource(context, Uri.parse(archivo.uri), null)
            val tipos = (0 until lector.trackCount).mapNotNull { lector.getTrackFormat(it).getString(MediaFormat.KEY_MIME) }
            tipos.all { it == MediaFormat.MIMETYPE_VIDEO_AVC || it == MediaFormat.MIMETYPE_AUDIO_AAC }
        } catch (e: IOException) {
            false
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
        proceso?.destroy()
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

    private val AVANCE = Regex("""^[a-z0-9_]+=.*""")
}
