package com.tgl.descargavideos

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.tgl.descargavideos.databinding.ActivityMainBinding
import com.tgl.descargavideos.databinding.FilaTrabajoBinding
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var vista: ActivityMainBinding
    private val filas = mutableMapOf<Long, FilaTrabajoBinding>()
    private val ajustes by lazy { getSharedPreferences("ajustes", Context.MODE_PRIVATE) }

    private val permiso = registerForActivityResult(ActivityResultContracts.RequestPermission()) { dado ->
        // El permiso de avisos es opcional; el de almacenamiento (Android 9 o menos) no.
        if (dado || Build.VERSION.SDK_INT >= 33) DescargaService.empezar(this)
        else Toast.makeText(this, "Sin ese permiso no puedo guardar los videos", Toast.LENGTH_LONG).show()
    }

    private val previa = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) {
            vista.enlace.setText("")
            empezar()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vista = ActivityMainBinding.inflate(layoutInflater)
        setContentView(vista.root)
        vista.raiz.respetarBarras()

        vista.pegar.setOnClickListener { pegar() }
        vista.descargar.setOnClickListener { pedir(vista.enlace.text.toString()) }
        vista.historial.setOnClickListener { startActivity(Intent(this, HistorialActivity::class.java)) }
        vista.version.text = "Versión ${BuildConfig.VERSION_NAME}"
        vista.actualizar.setOnClickListener { buscarVersion() }
        prepararCalidades()
        Cola.abrir(applicationContext)
        Cola.lista.observe(this, ::mostrar)

        if (savedInstanceState == null) {
            recibir(intent)
            thread { VersionNueva.buscar(applicationContext)?.let { runOnUiThread { ofrecerVersion(it) } } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        recibir(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Android solo deja leer el portapapeles cuando la app ya tiene el foco.
        if (hasFocus) ofrecerCopiado()
    }

    private fun recibir(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND) return
        // Al reabrir desde "recientes" Android repite el último intent; no hay que bajar de nuevo.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val texto = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        pedir(texto)
    }

    // ---- Enlaces ----

    private fun portapapeles() = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun copiado(): String? =
        portapapeles().primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()

    private fun ofrecerCopiado() {
        if (portapapeles().primaryClipDescription?.label == Compartir.ETIQUETA) return
        if (Build.VERSION.SDK_INT >= 26) {
            // La hora de lo copiado se puede ver sin leerlo, así Android no avisa "pegó del portapapeles" cada vez.
            val hora = portapapeles().primaryClipDescription?.timestamp ?: return
            if (hora == ajustes.getLong("copiado_hora", 0)) return
            ajustes.edit().putLong("copiado_hora", hora).apply()
        }
        val enlaces = Enlaces.buscarTodos(copiado() ?: return)
        val clave = enlaces.joinToString("\n")
        if (enlaces.isEmpty() || clave == ajustes.getString("copiado", null) || clave in vista.enlace.text.toString()) return
        ajustes.edit().putString("copiado", clave).apply()
        val texto = if (enlaces.size == 1) "Copiaste un enlace de ${Enlaces.red(enlaces.first())?.nombre}" else "Copiaste ${enlaces.size} enlaces"
        Snackbar.make(vista.raiz, texto, 10_000).setAction("Descargar") { pedir(clave) }.show()
    }

    /** Suma lo copiado a lo que ya haya, para juntar varios enlaces. */
    private fun pegar() {
        val texto = copiado()
        if (texto.isNullOrBlank()) {
            Toast.makeText(this, "No hay ningún enlace copiado", Toast.LENGTH_SHORT).show()
            return
        }
        val nuevos = Enlaces.buscarTodos(texto)
        val antes = Enlaces.buscarTodos(vista.enlace.text.toString())
        vista.enlace.setText(if (nuevos.isEmpty()) texto else (antes + nuevos).distinct().joinToString("\n"))
        vista.campo.error = null
    }

    private fun pedir(texto: String) {
        val enlaces = Enlaces.buscarTodos(texto)
        if (enlaces.isEmpty()) {
            vista.enlace.setText(texto)
            vista.campo.error = "Pega un enlace de Instagram, TikTok, Facebook, X o YouTube"
            return
        }
        vista.campo.error = null
        val calidad = calidadElegida()
        when {
            calidad != Calidad.Preguntar -> encolar(enlaces, calidad)
            enlaces.size == 1 -> previa.launch(PreviaActivity.intent(this, enlaces.first()))
            else -> elegirParaTodos(enlaces)
        }
    }

    private fun elegirParaTodos(enlaces: List<String>) {
        val calidades = listOf(Calidad.Maxima, Calidad.Hasta(1080), Calidad.Hasta(720), Calidad.Hasta(480), Calidad.Audio)
        MaterialAlertDialogBuilder(this)
            .setTitle("Calidad para los ${enlaces.size} enlaces")
            .setItems(arrayOf("Máxima", "1080p", "720p", "480p", "Solo audio")) { _, i -> encolar(enlaces, calidades[i]) }
            .show()
    }

    private fun encolar(enlaces: List<String>, calidad: Calidad) {
        enlaces.forEach { Cola.agregar(Pedido(it, calidad)) }
        vista.enlace.setText("")
        empezar()
    }

    private fun empezar() {
        val falta = when {
            Build.VERSION.SDK_INT >= 33 -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT <= 28 -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> null
        }?.takeIf { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (falta == null) DescargaService.empezar(this) else permiso.launch(falta)
    }

    // ---- Calidad ----

    /** Recuerda la última calidad elegida. */
    private fun prepararCalidades() {
        val chips = mapOf(
            vista.calidadPreguntar.id to Calidad.Preguntar,
            vista.calidadMaxima.id to Calidad.Maxima,
            vista.calidad1080.id to Calidad.Hasta(1080),
            vista.calidad720.id to Calidad.Hasta(720),
            vista.calidad480.id to Calidad.Hasta(480),
            vista.calidadAudio.id to Calidad.Audio,
        )
        val guardada = calidadElegida()
        vista.calidades.check(chips.entries.firstOrNull { it.value == guardada }?.key ?: vista.calidadPreguntar.id)
        vista.calidades.setOnCheckedStateChangeListener { _, ids ->
            val elegida = chips[ids.firstOrNull()] ?: return@setOnCheckedStateChangeListener
            ajustes.edit().putString("calidad", elegida.clave).apply()
        }
    }

    private fun calidadElegida() = Calidad.deClave(ajustes.getString("calidad", null))

    // ---- Cola ----

    private fun mostrar(trabajos: List<Trabajo>) {
        val vivos = trabajos.map { it.id }.toSet()
        filas.keys.filterNot { it in vivos }.forEach { vista.cola.removeView(filas.remove(it)?.root) }
        for (t in trabajos) {
            // Lo más nuevo queda arriba.
            val fila = filas.getOrPut(t.id) {
                FilaTrabajoBinding.inflate(layoutInflater, vista.cola, false).also { vista.cola.addView(it.root, 0) }
            }
            llenar(fila, t)
        }
        // Un video que se comprimió para WhatsApp se abre solo al terminar.
        trabajos.firstOrNull { it.original != null && it.fase == Fase.LISTO }?.let {
            Cola.quitar(it.id)
            Compartir.abrirWhatsapp(this, it.archivos)
        }
    }

    private fun llenar(fila: FilaTrabajoBinding, t: Trabajo) {
        fila.titulo.text = t.titulo
        fila.estado.text = t.mensaje
        val indeterminada = t.porcentaje == null
        if (fila.barra.isIndeterminate != indeterminada) {
            // El componente no permite cambiar de modo mientras está visible.
            fila.barra.isVisible = false
            fila.barra.isIndeterminate = indeterminada
        }
        fila.barra.isVisible = t.fase == Fase.EN_CURSO
        t.porcentaje?.let { fila.barra.setProgressCompat(it, true) }

        val hecho = t.fase == Fase.LISTO && t.pedido != null
        fila.cancelar.isVisible = t.activo
        fila.cancelar.setOnClickListener { DescargaService.cancelar(this, t.id) }
        fila.reintentar.isVisible = t.fase == Fase.FALLO
        fila.reintentar.setOnClickListener {
            Cola.cambiar(t.id) { it.copy(fase = Fase.ESPERA, mensaje = "En espera") }
            empezar()
        }
        fila.quitar.isVisible = !t.activo
        fila.quitar.setOnClickListener { Cola.quitar(t.id) }
        fila.acciones.isVisible = hecho
        if (hecho) {
            fila.ver.text = if (t.archivos.first().tipo == Tipo.AUDIO) "Escuchar" else "Ver"
            fila.ver.setOnClickListener { Compartir.abrir(this, t.archivos.first()) }
            fila.compartir.setOnClickListener { Compartir.compartir(this, t.archivos) }
            fila.whatsapp.setOnClickListener { Compartir.whatsapp(this, t.archivos, t.titulo) }
        }
    }

    private fun buscarVersion() {
        vista.actualizar.isEnabled = false
        vista.actualizar.text = "Buscando…"
        thread {
            val resultado = runCatching { VersionNueva.revisar(applicationContext) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                vista.actualizar.isEnabled = true
                vista.actualizar.text = "Buscar actualización"
                resultado
                    .onSuccess { if (it != null) ofrecerVersion(it) else avisar("Ya tienes la última versión") }
                    .onFailure {
                        Log.w("DescargaVideos", "No se pudo buscar una actualización", it)
                        avisar("No se pudo buscar. Revisa tu conexión e inténtalo de nuevo.")
                    }
            }
        }
    }

    private fun avisar(texto: String) = Snackbar.make(vista.raiz, texto, Snackbar.LENGTH_LONG).show()

    private fun ofrecerVersion(v: VersionNueva) {
        if (isFinishing) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Hay una versión nueva: ${v.nombre}")
            .setMessage(v.novedades ?: "Descárgala para tener lo último.")
            .setPositiveButton("Descargar") { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(v.url))) }
            .setNegativeButton("Ahora no", null)
            .show()
    }
}
