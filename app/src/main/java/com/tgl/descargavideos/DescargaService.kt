package com.tgl.descargavideos

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.yausername.youtubedl_android.YoutubeDLException
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** Atiende la cola de a uno, aunque se salga de la app. */
class DescargaService : Service() {

    private class Cancelado : Exception()

    private val candado = Any()
    private var trabajando = false
    @Volatile private var enCurso: Long? = null
    @Volatile private var cancelado = false
    private var sinSubtitulos = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        crearCanal()
        val tipo = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, AVISO, notificacion("Preparando…", null, true), tipo)

        if (intent?.action == CANCELAR) cancelar(intent.getLongExtra(ID, -1))
        synchronized(candado) {
            if (!trabajando) {
                trabajando = true
                thread(name = "descargas") { atender() }
            }
        }
        return START_NOT_STICKY
    }

    private fun cancelar(id: Long) {
        if (id == enCurso) {
            cancelado = true
            Motor.cancelar(PROCESO)
            Editor.cancelar()
        } else Cola.quitar(id)
    }

    private fun atender() {
        while (true) {
            val trabajo = synchronized(candado) {
                Cola.siguiente().also {
                    cancelado = false
                    enCurso = it?.id
                    if (it == null) {
                        trabajando = false
                        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            } ?: return
            atender(trabajo)
        }
    }

    private fun atender(t: Trabajo) {
        sinSubtitulos = false
        try {
            val archivos = when {
                t.pedido != null -> descargar(t, t.pedido)
                t.conversion != null -> listOf(convertir(t, t.original!!, t.conversion))
                else -> listOf(comprimir(t, t.original!!))
            }
            val mensaje = when {
                t.paraWhatsapp -> "Listo para enviar por WhatsApp."
                t.conversion != null -> "Listo: ${t.conversion.etiqueta} ${donde(archivos)}."
                else -> resumen(archivos)
            }
            Cola.cambiar(t.id) { it.copy(fase = Fase.LISTO, mensaje = mensaje, porcentaje = null, archivos = archivos) }
            avisar(t.id, mensaje)
        } catch (e: Exception) {
            if (cancelado || e is Cancelado) {
                t.pedido?.let { carpetaDe(it).deleteRecursively() }
                Cola.quitar(t.id)
                return
            }
            Log.e(ETIQUETA, "Falló ${t.titulo}", e)
            val mensaje = if (t.pedido != null) Errores.explicar(e.message.orEmpty()) else Errores.explicarEdicion(e)
            Cola.cambiar(t.id) { it.copy(fase = Fase.FALLO, mensaje = mensaje, porcentaje = null) }
            avisar(t.id, mensaje)
        }
    }

    private fun resumen(archivos: List<Archivo>): String {
        fun cuantos(tipo: Tipo, uno: String, varios: String) =
            archivos.count { it.tipo == tipo }.let { if (it == 0) null else if (it == 1) "1 $uno" else "$it $varios" }
        val partes = listOfNotNull(
            cuantos(Tipo.VIDEO, "video", "videos"), cuantos(Tipo.FOTO, "foto", "fotos"), cuantos(Tipo.AUDIO, "audio", "audios")
        )
        val nota = if (sinSubtitulos) " Va sin subtítulos: la red no los entregó." else ""
        return "Listo: ${partes.joinToString(" y ")} ${donde(archivos)}.$nota"
    }

    private fun donde(archivos: List<Archivo>) =
        if (archivos.all { it.tipo == Tipo.AUDIO }) "en tu carpeta Música" else "en tu galería"

    // ---- Descargas ----

    private fun descargar(t: Trabajo, pedido: Pedido): List<Archivo> {
        informar(t.id, "Preparando…", null)
        Motor.preparar(applicationContext)
        val recienActualizado = Motor.actualizar(applicationContext, forzar = false)
        return try {
            conReintentos(t.id) { intentar(t.id, pedido) }
        } catch (e: Exception) {
            if (cancelado || recienActualizado || Errores.esDeConexion(e.message.orEmpty())) throw e
            // Puede que la red haya cambiado hoy: se actualiza el motor y se intenta otra vez.
            Log.w(ETIQUETA, "Primer intento falló", e)
            informar(t.id, "Actualizando el motor…", null)
            Motor.olvidar(pedido.enlace)
            if (!Motor.actualizar(applicationContext, forzar = true)) throw e
            conReintentos(t.id) { intentar(t.id, pedido) }
        }
    }

    /** Si se corta el internet, espera a que vuelva y sigue donde quedó. */
    private fun <T> conReintentos(id: Long, hacer: () -> T): T {
        var intentos = 0
        while (true) {
            try {
                return hacer()
            } catch (e: Exception) {
                if (cancelado || !Errores.esDeConexion(e.message.orEmpty()) || ++intentos > MAX_CORTES) throw e
                Log.w(ETIQUETA, "Corte de conexión $intentos", e)
                informar(id, "Sin internet. Sigo apenas vuelva la conexión…", null)
                val limite = System.currentTimeMillis() + ESPERA_CORTE
                do {
                    Thread.sleep(3000)
                    if (cancelado) throw Cancelado()
                } while (!Internet.hay(applicationContext) && System.currentTimeMillis() < limite)
            }
        }
    }

    private fun carpetaDe(pedido: Pedido) =
        File(cacheDir, "descargas/${"${pedido.enlace} ${pedido.calidad.clave}".hashCode().toUInt()}")

    private fun intentar(id: Long, pedido: Pedido): List<Archivo> {
        revisar()
        informar(id, "Buscando la publicación…", null)
        val publicacion = Motor.consultar(applicationContext, pedido.enlace, PROCESO)
            ?: throw IOException("no video")
        revisar()
        Cola.cambiar(id) { it.copy(titulo = publicacion.titulo, miniatura = publicacion.miniatura) }

        val carpeta = carpetaDe(pedido)
        val listos = mutableListOf<File>()
        if (publicacion.videos > 0) {
            var ultimo = -1
            val avance = { p: Int ->
                if (p in 0..100 && p != ultimo) {
                    ultimo = p
                    informar(id, "Descargando… $p %", p)
                }
            }
            val bajados = try {
                Motor.descargar(applicationContext, pedido, carpeta, PROCESO, avance)
            } catch (e: YoutubeDLException) {
                // YouTube limita seguido los subtítulos; por eso no se pierde el video.
                if (cancelado || pedido.subtitulo == null || "subtitles" !in e.message.orEmpty()) throw e
                Log.w(ETIQUETA, "Sin subtítulos", e)
                Motor.descargar(applicationContext, pedido.copy(subtitulo = null), carpeta, PROCESO, avance)
            }
            if (pedido.subtitulo != null && pedido.calidad != Calidad.Audio && Motor.subtitulos(carpeta) == null) sinSubtitulos = true
            revisar()
            listos += if (bajados.size == 1) listOf(editar(id, pedido, bajados.first(), carpeta)) else bajados
        }
        if (publicacion.fotos.isNotEmpty() && (pedido.conFotos || publicacion.videos == 0)) {
            listos += bajarFotos(id, pedido, publicacion.fotos, carpeta)
        }
        if (listos.isEmpty()) throw IOException("no video")

        informar(id, "Guardando…", null)
        val red = Enlaces.red(pedido.enlace)
        val guardados = listos.map { Galeria.guardar(applicationContext, it, red) }
        Historial.agregar(applicationContext, publicacion.titulo, pedido.enlace, publicacion.descripcion, guardados)
        carpeta.deleteRecursively()
        return guardados
    }

    private fun editar(id: Long, pedido: Pedido, original: File, carpeta: File): File {
        val audio = pedido.calidad == Calidad.Audio
        val subtitulos = if (audio || pedido.subtitulo == null) null else Motor.subtitulos(carpeta)
        if (pedido.recorte == null && subtitulos == null) return original
        val mensaje = when {
            subtitulos == null -> "Recortando"
            pedido.recorte == null -> "Poniendo los subtítulos"
            else -> "Recortando y poniendo los subtítulos"
        }
        informar(id, "$mensaje…", null)
        val editado = File(File(carpeta, "editado").apply { mkdirs() }, original.nameWithoutExtension + if (audio) ".m4a" else ".mp4")
        // Con un nombre simple para que ffmpeg no tropiece con caracteres especiales.
        val limpios = subtitulos?.copyTo(File(carpeta, "editado/textos.srt"), overwrite = true)
        Editor.editar(applicationContext, original, editado, pedido.recorte, limpios, Editor.segundos(original)) { p ->
            informar(id, "$mensaje… $p %", p)
        }
        revisar()
        return editado
    }

    private fun bajarFotos(id: Long, pedido: Pedido, fotos: List<String>, carpeta: File): List<File> {
        val destino = File(carpeta, "fotos").apply { mkdirs() }
        val base = "${Enlaces.red(pedido.enlace)?.nombre ?: "Foto"}_${pedido.enlace.hashCode().toUInt()}"
        return fotos.mapIndexed { i, foto ->
            revisar()
            informar(id, "Descargando foto ${i + 1} de ${fotos.size}…", i * 100 / fotos.size)
            Internet.foto(foto, pedido.enlace, destino, "${base}_${i + 1}")
        }
    }

    // ---- WhatsApp y conversiones ----

    private fun comprimir(t: Trabajo, original: Archivo): Archivo {
        informar(t.id, "Preparando para WhatsApp…", null)
        val carpeta = File(cacheDir, "whatsapp").apply { mkdirs() }
        // WhatsApp copia el archivo al enviarlo; los de otros días ya no hacen falta.
        carpeta.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > UN_DIA }.forEach { it.delete() }
        val salida = File(carpeta, "video_${t.id}.mp4")
        try {
            conCopia(original) { copia, _ ->
                Editor.comprimir(applicationContext, copia, salida, Editor.segundos(copia)) { p ->
                    informar(t.id, "Preparando para WhatsApp… $p %", p)
                }
                revisar()
            }
        } catch (e: Exception) {
            salida.delete()
            throw e
        }
        return Archivo(Galeria.paraCompartir(applicationContext, salida).toString(), Tipo.VIDEO, salida.length())
    }

    private fun convertir(t: Trabajo, original: Archivo, c: Conversion): Archivo {
        val mensaje = if (c.mejora == Mejora.NO) "Convirtiendo" else "Mejorando"
        informar(t.id, "$mensaje…", null)
        return conCopia(original) { copia, carpeta ->
            val medio = Editor.medio(applicationContext, original)
            val salida = File(carpeta, "${nombreDeArchivo("${t.titulo} ${c.etiqueta}")}_${t.id}.${c.salida.extension}")
            var ultimo = -1
            Editor.convertir(applicationContext, copia, salida, medio, c) { p ->
                if (p != ultimo) {
                    ultimo = p
                    informar(t.id, "$mensaje… $p %", p)
                }
            }
            revisar()
            informar(t.id, "Guardando…", null)
            val guardado = Galeria.guardar(applicationContext, salida, Enlaces.red(c.enlace))
            Historial.agregar(applicationContext, "${t.titulo} (${c.etiqueta})", c.enlace, null, listOf(guardado))
            guardado
        }
    }

    /** ffmpeg no puede leer directo de la galería, así que trabaja sobre una copia que se borra al final. */
    private fun <T> conCopia(original: Archivo, hacer: (copia: File, carpeta: File) -> T): T {
        Motor.preparar(applicationContext)
        val carpeta = File(cacheDir, "trabajo")
        // Si Android cerró la app a medias, lo que quedó puede pesar mucho.
        carpeta.deleteRecursively()
        carpeta.mkdirs()
        val seguro = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$ETIQUETA:conversion")
        // Con la pantalla apagada el procesador se dormiría y no avanzaría.
        seguro.acquire(MAX_CONVERSION)
        try {
            val copia = File(carpeta, "original")
            val entrada = contentResolver.openInputStream(Uri.parse(original.uri)) ?: throw IOException("El archivo ya no está")
            entrada.use { e -> copia.outputStream().use { e.copyTo(it) } }
            revisar()
            return hacer(copia, carpeta)
        } finally {
            if (seguro.isHeld) seguro.release()
            carpeta.deleteRecursively()
        }
    }

    // ---- Avisos ----

    private fun revisar() {
        if (cancelado) throw Cancelado()
    }

    private fun informar(id: Long, mensaje: String, porcentaje: Int?) {
        Cola.cambiar(id) { it.copy(fase = Fase.EN_CURSO, mensaje = mensaje, porcentaje = porcentaje) }
        avisos().notify(AVISO, notificacion(mensaje, porcentaje, true))
    }

    private fun avisar(id: Long, mensaje: String) =
        avisos().notify("fin", id.toInt(), notificacion(mensaje, null, false, Cola.buscar(id)?.titulo))

    private fun avisos() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun notificacion(mensaje: String, porcentaje: Int?, enCurso: Boolean, titulo: String? = null): Notification {
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_aviso)
            .setContentTitle(titulo ?: getString(R.string.app_name))
            .setContentText(mensaje)
            .setContentIntent(abrir)
            .setOngoing(enCurso)
            .setAutoCancel(!enCurso)
            .setOnlyAlertOnce(true)
            .apply { if (enCurso) setProgress(100, porcentaje ?: 0, porcentaje == null) }
            .build()
    }

    private fun crearCanal() {
        if (Build.VERSION.SDK_INT >= 26) {
            avisos().createNotificationChannel(
                NotificationChannel(CANAL, "Descargas", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    companion object {
        private const val ETIQUETA = "DescargaVideos"
        private const val CANAL = "descargas"
        private const val PROCESO = "descarga"
        private const val CANCELAR = "cancelar"
        private const val ID = "id"
        private const val AVISO = 1
        private const val MAX_CORTES = 10
        private const val ESPERA_CORTE = 15 * 60 * 1000L
        private const val UN_DIA = 24 * 60 * 60 * 1000L
        private const val MAX_CONVERSION = 6 * 60 * 60 * 1000L

        /** Hay que llamarlo después de agregar algo a la [Cola]. */
        fun empezar(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, DescargaService::class.java))
        }

        fun cancelar(context: Context, id: Long) {
            ContextCompat.startForegroundService(
                context, Intent(context, DescargaService::class.java).setAction(CANCELAR).putExtra(ID, id)
            )
        }
    }
}
