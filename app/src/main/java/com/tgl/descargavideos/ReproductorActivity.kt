package com.tgl.descargavideos

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.Log
import android.view.View
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.tgl.descargavideos.databinding.ActivityReproductorBinding
import org.json.JSONArray

/** Reproduce lo descargado sin salir de la app. Se detiene al dejar la pantalla. */
@OptIn(UnstableApi::class)
class ReproductorActivity : AppCompatActivity(), Player.Listener {

    private lateinit var vista: ActivityReproductorBinding
    private lateinit var archivos: List<Archivo>
    private var reproductor: ExoPlayer? = null
    private var indice = 0
    private var posicion = 0L
    private var seguir = true
    private var acostado = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        archivos = JSONArray(intent.getStringExtra(ARCHIVOS)).objetos().map(Archivo::de)
        savedInstanceState?.let {
            indice = it.getInt(INDICE)
            posicion = it.getLong(POSICION)
            seguir = it.getBoolean(SEGUIR)
            acostado = it.getBoolean(ACOSTADO)
        }
        vista = ActivityReproductorBinding.inflate(layoutInflater)
        setContentView(vista.root)
        ocultarBarras()

        vista.titulo.text = intent.getStringExtra(TITULO)
        vista.volver.setOnClickListener { finish() }
        vista.mas.setOnClickListener { abrirMenu() }
        vista.otra.setOnClickListener { Compartir.abrirConOtra(this, actual()) }
        vista.reproductor.setShowPreviousButton(archivos.size > 1)
        vista.reproductor.setShowNextButton(archivos.size > 1)
        vista.reproductor.setControllerVisibilityListener(
            PlayerView.ControllerVisibilityListener { vista.barra.isVisible = it == View.VISIBLE || vista.fallo.isVisible },
        )
    }

    override fun onStart() {
        super.onStart()
        reproductor = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also {
                it.addListener(this)
                vista.reproductor.player = it
                it.setMediaItems(archivos.map { a -> MediaItem.fromUri(a.uri) }, indice, posicion)
                it.playWhenReady = seguir
                it.prepare()
            }
    }

    override fun onStop() {
        super.onStop()
        reproductor?.let {
            recordar(it)
            it.release()
        }
        reproductor = null
        vista.reproductor.player = null
    }

    override fun onSaveInstanceState(salida: Bundle) {
        super.onSaveInstanceState(salida)
        // Antes de Android 9 esto llega antes que onStop, con el reproductor todavía abierto.
        reproductor?.let(::recordar)
        salida.putInt(INDICE, indice)
        salida.putLong(POSICION, posicion)
        salida.putBoolean(SEGUIR, seguir)
        salida.putBoolean(ACOSTADO, acostado)
    }

    private fun recordar(r: ExoPlayer) {
        indice = r.currentMediaItemIndex
        posicion = r.currentPosition
        seguir = r.playWhenReady
    }

    private fun actual() = archivos[reproductor?.currentMediaItemIndex ?: indice]

    // ---- Avisos del reproductor ----

    override fun onMediaItemTransition(item: MediaItem?, motivo: Int) {
        val audio = actual().tipo == Tipo.AUDIO
        // Con el audio no hay nada que tapar, así que los controles se quedan.
        vista.reproductor.controllerShowTimeoutMs = if (audio) 0 else CONTROLES_MS
        if (audio) vista.reproductor.showController()
    }

    override fun onIsPlayingChanged(reproduciendo: Boolean) {
        vista.reproductor.keepScreenOn = reproduciendo && actual().tipo == Tipo.VIDEO
    }

    override fun onVideoSizeChanged(medida: VideoSize) {
        // Un video vertical ya llena el teléfono parado: el botón de girar solo hace falta en los horizontales.
        val horizontal = medida.width * medida.pixelWidthHeightRatio > medida.height
        if (horizontal) {
            vista.reproductor.setFullscreenButtonClickListener(::girar)
            vista.reproductor.setFullscreenButtonState(acostado)
        } else {
            // El método nuevo no esconde el botón al pasarle null; este sí.
            @Suppress("DEPRECATION")
            vista.reproductor.setControllerOnFullScreenModeChangedListener(null)
            if (medida.height > 0) girar(false)
        }
    }

    private fun girar(acostar: Boolean) {
        acostado = acostar
        requestedOrientation =
            if (acostar) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    override fun onPlayerErrorChanged(error: PlaybackException?) {
        vista.fallo.isVisible = error != null
        vista.reproductor.useController = error == null
        if (error == null) return
        Log.w("DescargaVideos", "No se pudo reproducir ${actual().uri}", error)
        vista.barra.isVisible = true
        val falta = error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND
        vista.motivo.text = if (falta) "Este archivo ya no está en el teléfono." else "No se pudo reproducir aquí."
        vista.otra.isVisible = !falta
    }

    // ---- Pantalla ----

    private fun abrirMenu() {
        val menu = PopupMenu(this, vista.mas)
        menu.menu.add("Convertir o mejorar").setOnMenuItemClickListener {
            startActivity(
                ConvertirActivity.intent(this, actual(), intent.getStringExtra(TITULO).orEmpty(), intent.getStringExtra(ENLACE).orEmpty())
            )
            true
        }
        menu.menu.add("Compartir").setOnMenuItemClickListener { Compartir.compartir(this, listOf(actual())); true }
        menu.menu.add("Abrir con otra app").setOnMenuItemClickListener { Compartir.abrirConOtra(this, actual()); true }
        menu.show()
    }

    private fun ocultarBarras() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // El video usa toda la pantalla; el título y los botones esquivan la cámara.
        ViewCompat.setOnApplyWindowInsetsListener(vista.barra) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = b.left, top = b.top, right = b.right)
            insets
        }
    }

    companion object {
        private const val ARCHIVOS = "archivos"
        private const val TITULO = "titulo"
        private const val ENLACE = "enlace"
        private const val INDICE = "indice"
        private const val POSICION = "posicion"
        private const val SEGUIR = "seguir"
        private const val ACOSTADO = "acostado"
        private const val CONTROLES_MS = 3000

        fun intent(context: Context, archivos: List<Archivo>, titulo: String, enlace: String): Intent =
            Intent(context, ReproductorActivity::class.java)
                .putExtra(ARCHIVOS, archivos.aJson().toString()).putExtra(TITULO, titulo).putExtra(ENLACE, enlace)
    }
}
