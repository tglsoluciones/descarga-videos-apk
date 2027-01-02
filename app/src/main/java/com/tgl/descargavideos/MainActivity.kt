package com.tgl.descargavideos

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.MenuItemCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.tgl.descargavideos.databinding.ActivityMainBinding
import com.tgl.descargavideos.databinding.FichaChicaBinding
import com.tgl.descargavideos.databinding.FichaGrandeBinding
import com.tgl.descargavideos.databinding.FilaTrabajoBinding
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private lateinit var vista: ActivityMainBinding
    private val filas = mutableMapOf<Long, FilaTrabajoBinding>()
    private var terminados = emptySet<Long>()
    private var recientes: List<Registro>? = null
    private var buscandoVersion = false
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

    private val delTelefono = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        // Así se puede leer aunque la conversión espere su turno o se cierre esta pantalla.
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            .onFailure { Log.w("DescargaVideos", "Permiso solo por ahora", it) }
        startActivity(ConvertirActivity.intent(this, Archivo(uri.toString(), Tipo.VIDEO, 0), nombreDe(uri), ""))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vista = ActivityMainBinding.inflate(layoutInflater)
        setContentView(vista.root)
        vista.raiz.respetarBarras(vista.panel)
        // En Android 14 o anterior la barra de navegación no es transparente.
        @Suppress("DEPRECATION")
        window.navigationBarColor = ContextCompat.getColor(this, R.color.panel)

        vista.pegar.setOnClickListener { pegar() }
        vista.descargar.setOnClickListener { pedir(vista.enlace.text.toString()) }
        vista.limpiar.setOnClickListener { vista.enlace.setText("") }
        vista.enlace.doAfterTextChanged {
            vista.limpiar.isVisible = !it.isNullOrEmpty()
            vista.iconoEnlace.isVisible = it.isNullOrEmpty()
            vista.error.isVisible = false
        }
        vista.verTodo.setOnClickListener { abrirHistorial() }
        vista.menu.setOnClickListener { abrirMenu() }
        prepararCalidades()
        Cola.abrir(applicationContext)
        Cola.lista.observe(this, ::mostrar)

        if (savedInstanceState == null) {
            recibir(intent)
            thread { VersionNueva.buscar(applicationContext)?.let { runOnUiThread { ofrecerVersion(it) } } }
        }
    }

    override fun onResume() {
        super.onResume()
        // En el historial se pudo borrar algo.
        mostrarRecientes()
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
        if (intent.action == EMPEZAR) {
            vista.contenido.smoothScrollTo(0, 0)
            empezar()
        }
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
        val texto = if (enlaces.size == 1) "Copiaste un enlace de ${Enlaces.sitio(enlaces.first())}" else "Copiaste ${enlaces.size} enlaces"
        Snackbar.make(vista.raiz, texto, 10_000).setAnchorView(vista.panel).setAction("Descargar") { pedir(clave) }.show()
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
    }

    private fun pedir(texto: String) {
        val enlaces = Enlaces.buscarTodos(texto)
        if (enlaces.isEmpty()) {
            vista.enlace.setText(texto)
            vista.error.text = "Ahí no hay ningún enlace. Copia el de la página del video y pégalo aquí."
            vista.error.isVisible = true
            return
        }
        vista.error.isVisible = false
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
        vista.contenido.smoothScrollTo(0, 0)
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
        // La calidad elegida puede haber quedado fuera de la pantalla.
        vista.filaCalidades.post {
            findViewById<View>(vista.calidades.checkedChipId)?.let { vista.filaCalidades.scrollTo(it.left, 0) }
        }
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
        trabajos.firstOrNull { it.paraWhatsapp && it.fase == Fase.LISTO }?.let {
            Cola.quitar(it.id)
            Compartir.abrirWhatsapp(this, it.archivos)
        }
        vista.tituloCola.isVisible = trabajos.isNotEmpty()
        vista.tituloCola.text = when {
            trabajos.none { it.activo } -> "Terminado"
            trabajos.any { it.activo && it.pedido == null } -> "En curso"
            else -> "Bajando ahora"
        }
        val ahora = trabajos.filter { it.fase == Fase.LISTO }.map { it.id }.toSet()
        if (ahora != terminados) {
            terminados = ahora
            mostrarRecientes()
        }
        vista.vacio.isVisible = trabajos.isEmpty() && recientes.isNullOrEmpty()
    }

    private fun llenar(fila: FilaTrabajoBinding, t: Trabajo) {
        val enCurso = t.fase == Fase.EN_CURSO
        fila.grande.isVisible = enCurso
        fila.chica.isVisible = !enCurso
        ponerMiniatura(if (enCurso) fila.portada else fila.miniatura, t)
        if (enCurso) llenarEnCurso(fila, t) else llenarQuieto(fila, t)
    }

    private fun ponerMiniatura(imagen: ImageView, t: Trabajo) {
        val archivo = t.archivos.firstOrNull() ?: t.original
        when {
            archivo != null -> Miniaturas.poner(imagen, archivo)
            t.miniatura != null && t.pedido != null -> Miniaturas.poner(imagen, t.miniatura, t.pedido.enlace)
            else -> Miniaturas.quitar(imagen)
        }
    }

    private fun llenarEnCurso(fila: FilaTrabajoBinding, t: Trabajo) {
        fila.titulo.text = t.titulo
        fila.estado.text = t.mensaje
        val indeterminada = t.porcentaje == null
        if (fila.barra.isIndeterminate != indeterminada) {
            // El componente no permite cambiar de modo mientras está visible.
            fila.barra.isInvisible = true
            fila.barra.isIndeterminate = indeterminada
        }
        fila.barra.isInvisible = false
        t.porcentaje?.let { fila.barra.setProgressCompat(it, true) }
        fila.cancelar.setOnClickListener { DescargaService.cancelar(this, t.id) }
    }

    private fun llenarQuieto(fila: FilaTrabajoBinding, t: Trabajo) {
        fila.tituloChica.text = t.titulo
        fila.estadoChica.text = t.mensaje
        fila.nota.isVisible = t.archivos.firstOrNull()?.tipo == Tipo.AUDIO
        fila.quitar.contentDescription = if (t.activo) "Cancelar" else "Quitar de la lista"
        fila.quitar.setOnClickListener { if (t.activo) DescargaService.cancelar(this, t.id) else Cola.quitar(t.id) }

        val hecho = t.fase == Fase.LISTO && !t.paraWhatsapp
        listOf(fila.ver, fila.compartir, fila.whatsapp).forEach { it.isVisible = hecho }
        val convertible = if (hecho) t.archivos.convertible() else null
        fila.convertir.isVisible = convertible != null
        fila.reintentar.isVisible = t.fase == Fase.FALLO
        fila.acciones.isVisible = hecho || t.fase == Fase.FALLO
        fila.reintentar.setOnClickListener {
            Cola.cambiar(t.id) { it.copy(fase = Fase.ESPERA, mensaje = "En espera") }
            empezar()
        }
        if (hecho) {
            val enlace = t.pedido?.enlace ?: t.conversion?.enlace.orEmpty()
            fila.convertir.setOnClickListener { convertible?.let { startActivity(ConvertirActivity.intent(this, it, t.titulo, enlace)) } }
            fila.ver.text = if (t.archivos.first().tipo == Tipo.AUDIO) "Escuchar" else "Ver"
            fila.ver.setOnClickListener { Compartir.abrir(this, t.archivos, t.titulo, enlace) }
            fila.compartir.setOnClickListener { Compartir.compartir(this, t.archivos) }
            fila.whatsapp.setOnClickListener { Compartir.whatsapp(this, t.archivos, t.titulo) }
        }
    }

    // ---- Lo último ----

    /** El más nuevo en grande y los siguientes de a dos. Lo recién terminado ya se ve arriba, en la cola. */
    private fun mostrarRecientes() {
        val trabajos = Cola.lista.value.orEmpty()
        val enCola = trabajos.flatMap { it.archivos }.map { it.uri }.toSet()
        val lista = Historial.leer(this).filter { r -> r.archivos.none { it.uri in enCola } }.take(RECIENTES)
        if (lista == recientes) return
        recientes = lista
        vista.zonaRecientes.isVisible = lista.isNotEmpty()
        vista.vacio.isVisible = lista.isEmpty() && trabajos.isEmpty()
        vista.recientes.removeAllViews()
        val primero = lista.firstOrNull() ?: return
        FichaGrandeBinding.inflate(layoutInflater, vista.recientes, true).let {
            it.titulo.text = primero.titulo
            llenarFicha(it.root, it.miniatura, it.nota, it.ver, it.detalle, primero)
        }
        val espacio = resources.getDimensionPixelSize(R.dimen.entre_fichas)
        for (par in lista.drop(1).chunked(2)) {
            val fila = LinearLayout(this).apply { updatePadding(top = espacio) }
            for ((i, r) in par.withIndex()) {
                if (i > 0) fila.addView(Space(this), espacio, 1)
                val ficha = FichaChicaBinding.inflate(layoutInflater, fila, true)
                ficha.titulo.text = r.titulo
                llenarFicha(ficha.root, ficha.miniatura, ficha.nota, ficha.ver, ficha.detalle, r)
            }
            if (par.size == 1) {
                fila.addView(Space(this), espacio, 1)
                fila.addView(Space(this), LinearLayout.LayoutParams(0, 1, 1f))
            }
            vista.recientes.addView(fila)
        }
    }

    private fun llenarFicha(raiz: View, imagen: ImageView, nota: View, ver: View, detalle: TextView, r: Registro) {
        val archivo = r.archivos.first()
        Miniaturas.poner(imagen, archivo)
        nota.isVisible = archivo.tipo == Tipo.AUDIO
        ver.isVisible = archivo.tipo != Tipo.FOTO
        detalle.text = r.resumen(this)
        raiz.setOnClickListener { Compartir.abrir(this, r.archivos, r.titulo, r.enlace) }
    }

    private fun nombreDe(uri: Uri): String =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()?.substringBeforeLast('.')?.ifBlank { null } ?: "Video del teléfono"

    private fun abrirHistorial() = startActivity(Intent(this, HistorialActivity::class.java))

    // ---- Menú y versiones ----

    private fun abrirMenu() {
        val menu = PopupMenu(this, vista.menu)
        val color = ColorStateList.valueOf(ContextCompat.getColor(this, R.color.fondo))
        fun agregar(texto: String, icono: Int, hacer: () -> Unit) {
            val opcion = menu.menu.add(texto).setIcon(icono).setOnMenuItemClickListener { hacer(); true }
            MenuItemCompat.setIconTintList(opcion, color)
        }
        agregar("Convertir un video del teléfono", R.drawable.ic_convertir) {
            delTelefono.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
        }
        agregar("Buscar actualización", R.drawable.ic_buscar_version, ::buscarVersion)
        agregar("Historial", R.drawable.ic_reloj, ::abrirHistorial)
        menu.menu.add("Versión ${BuildConfig.VERSION_NAME}").isEnabled = false
        menu.setForceShowIcon(true)
        menu.show()
    }

    private fun buscarVersion() {
        if (buscandoVersion) return
        buscandoVersion = true
        val espera = avisar("Buscando actualización…", Snackbar.LENGTH_INDEFINITE)
        thread {
            val resultado = runCatching { VersionNueva.revisar(applicationContext) }
            runOnUiThread {
                buscandoVersion = false
                if (isDestroyed) return@runOnUiThread
                espera.dismiss()
                resultado
                    .onSuccess { if (it != null) ofrecerVersion(it) else avisar("Ya tienes la última versión") }
                    .onFailure {
                        Log.w("DescargaVideos", "No se pudo buscar una actualización", it)
                        avisar("No se pudo buscar. Revisa tu conexión e inténtalo de nuevo.")
                    }
            }
        }
    }

    private fun avisar(texto: String, duracion: Int = Snackbar.LENGTH_LONG) =
        Snackbar.make(vista.raiz, texto, duracion).setAnchorView(vista.panel).apply { show() }

    private fun ofrecerVersion(v: VersionNueva) {
        if (isFinishing) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Hay una versión nueva: ${v.nombre}")
            .setMessage(v.novedades ?: "Descárgala para tener lo último.")
            .setPositiveButton("Descargar") { _, _ -> startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(v.url))) }
            .setNegativeButton("Ahora no", null)
            .show()
    }

    companion object {
        private const val RECIENTES = 5
        private const val EMPEZAR = "com.tgl.descargavideos.EMPEZAR"

        /** Vuelve a esta pantalla, que muestra el avance, y atiende lo que se acaba de agregar a la [Cola]. */
        fun empezar(context: Context): Intent = Intent(context, MainActivity::class.java).setAction(EMPEZAR)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
