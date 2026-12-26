package com.tgl.descargavideos

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Log
import android.widget.RadioButton
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.tgl.descargavideos.databinding.ActivityPreviaBinding
import kotlin.concurrent.thread

class PreviaModelo(app: Application) : AndroidViewModel(app) {
    sealed interface Resultado {
        data class Bien(val publicacion: Publicacion) : Resultado
        data class Mal(val mensaje: String) : Resultado
    }

    private val _resultado = MutableLiveData<Resultado?>()
    val resultado: LiveData<Resultado?> get() = _resultado
    private val _imagen = MutableLiveData<Bitmap>()
    val imagen: LiveData<Bitmap> get() = _imagen
    private var pedido = false

    // Se conservan al girar el teléfono.
    var opcion = 0
    var subtitulo: Subtitulo? = null

    fun buscar(enlace: String) {
        if (pedido) return
        pedido = true
        _resultado.value = null
        thread(name = "consulta") {
            val app = getApplication<Application>()
            val r = try {
                Motor.preparar(app)
                val reciente = Motor.actualizar(app, forzar = false)
                val p = try {
                    Motor.consultar(app, enlace, PROCESO)
                } catch (e: Exception) {
                    if (reciente || Errores.esDeConexion(e.message.orEmpty()) || !Motor.actualizar(app, forzar = true)) throw e
                    Motor.consultar(app, enlace, PROCESO)
                }
                if (p == null) Resultado.Mal(Errores.SIN_CONTENIDO) else Resultado.Bien(p)
            } catch (e: Exception) {
                Log.e("DescargaVideos", "Falló la consulta", e)
                Resultado.Mal(Errores.explicar(e.message.orEmpty()))
            }
            _resultado.postValue(r)
            val miniatura = (r as? Resultado.Bien)?.publicacion?.miniatura ?: return@thread
            try {
                val bytes = Internet.bytes(miniatura, enlace)
                val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medidas)
                val opciones = BitmapFactory.Options().apply { inSampleSize = maxOf(1, medidas.outWidth / 1000) }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opciones)?.let(_imagen::postValue)
            } catch (e: Exception) {
                Log.w("DescargaVideos", "Sin miniatura", e)
            }
        }
    }

    fun reintentar(enlace: String) {
        pedido = false
        buscar(enlace)
    }

    override fun onCleared() = Motor.cancelar(PROCESO)

    private companion object {
        const val PROCESO = "consulta"
    }
}

/** Muestra qué hay en un enlace y deja elegir cómo bajarlo. */
class PreviaActivity : AppCompatActivity() {

    private lateinit var vista: ActivityPreviaBinding
    private val modelo by viewModels<PreviaModelo>()
    private val enlace by lazy { intent.getStringExtra(ENLACE).orEmpty() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vista = ActivityPreviaBinding.inflate(layoutInflater)
        setContentView(vista.root)
        vista.root.respetarBarras()
        vista.barra.setNavigationOnClickListener { finish() }
        vista.reintentar.setOnClickListener { modelo.reintentar(enlace) }

        modelo.resultado.observe(this) { r ->
            vista.cargando.isVisible = r == null
            vista.fallo.isVisible = r is PreviaModelo.Resultado.Mal
            vista.contenido.isVisible = r is PreviaModelo.Resultado.Bien
            vista.descargar.isVisible = r is PreviaModelo.Resultado.Bien
            when (r) {
                is PreviaModelo.Resultado.Bien -> mostrar(r.publicacion)
                is PreviaModelo.Resultado.Mal -> vista.mensaje.text = r.mensaje
                null -> Unit
            }
        }
        modelo.imagen.observe(this) {
            vista.miniatura.setImageBitmap(it)
            vista.miniatura.isVisible = true
        }
        modelo.buscar(enlace)
    }

    private fun mostrar(p: Publicacion) {
        vista.titulo.text = p.titulo
        val cantidad = listOfNotNull(
            if (p.videos > 1) "${p.videos} videos" else null,
            when (p.fotos.size) { 0 -> null; 1 -> "1 foto"; else -> "${p.fotos.size} fotos" },
        ).joinToString(" y ").ifEmpty { null }
        vista.detalle.text = listOfNotNull(p.autor, p.segundos?.let { reloj(it.toInt()) }, cantidad).joinToString(" · ")

        vista.copiar.isVisible = p.descripcion != null
        vista.copiar.setOnClickListener { Compartir.copiar(this, p.descripcion.orEmpty(), "Descripción copiada") }

        vista.calidades.removeAllViews()
        p.opciones.forEachIndexed { i, opcion ->
            val boton = layoutInflater.inflate(R.layout.opcion_calidad, vista.calidades, false) as RadioButton
            boton.id = i + 1
            boton.text = opcion.texto
            vista.calidades.addView(boton)
        }
        vista.tituloCalidad.isVisible = p.opciones.isNotEmpty()
        if (p.opciones.isNotEmpty()) vista.calidades.check(modelo.opcion.coerceIn(p.opciones.indices) + 1)
        vista.calidades.setOnCheckedChangeListener { _, id ->
            modelo.opcion = id - 1
            mostrarSubtitulos(p)
        }

        vista.fotos.isVisible = p.fotos.isNotEmpty() && p.videos > 0
        vista.fotos.text = if (p.fotos.size == 1) "Guardar también la foto" else "Guardar también las ${p.fotos.size} fotos"

        prepararRecorte(p)
        mostrarSubtitulos(p)
        vista.descargar.text = if (p.videos > 0) "Descargar" else if (p.fotos.size == 1) "Guardar la foto" else "Guardar las ${p.fotos.size} fotos"
        vista.descargar.setOnClickListener { descargar(p) }
    }

    private fun prepararRecorte(p: Publicacion) {
        val total = p.segundos?.toInt() ?: 0
        val sirve = p.videos == 1 && total >= 2
        vista.recortar.isVisible = sirve
        if (!sirve) {
            vista.zonaRecorte.isVisible = false
            return
        }
        val rango = vista.rango
        rango.valueFrom = 0f
        rango.valueTo = total.toFloat()
        rango.stepSize = 1f
        if (rango.values.size != 2 || rango.values.last() > total) rango.setValues(0f, total.toFloat())
        rango.setMinSeparationValue(1f)
        rango.setLabelFormatter { reloj(it.toInt()) }
        val escribir = {
            val (a, b) = rango.values.map { it.toInt() }
            vista.textoRecorte.text = "De ${reloj(a)} a ${reloj(b)} (${reloj(b - a)})"
        }
        rango.clearOnChangeListeners()
        rango.addOnChangeListener { _, _, _ -> escribir() }
        escribir()
        vista.recortar.setOnCheckedChangeListener { _, si -> vista.zonaRecorte.isVisible = si }
        vista.zonaRecorte.isVisible = vista.recortar.isChecked
        // Con el deslizador es difícil acertar el segundo exacto en un video largo.
        vista.inicioMenos.setOnClickListener { mover(0, -1) }
        vista.inicioMas.setOnClickListener { mover(0, 1) }
        vista.finMenos.setOnClickListener { mover(1, -1) }
        vista.finMas.setOnClickListener { mover(1, 1) }
    }

    private fun mover(cual: Int, cuanto: Int) {
        val valores = vista.rango.values.toMutableList()
        valores[cual] = (valores[cual] + cuanto).coerceIn(vista.rango.valueFrom, vista.rango.valueTo)
        if (valores[1] - valores[0] >= 1f) vista.rango.values = valores
    }

    private fun calidad(p: Publicacion) = p.opciones.getOrNull(modelo.opcion)?.calidad ?: Calidad.Maxima

    private fun mostrarSubtitulos(p: Publicacion) {
        vista.subtitulos.isVisible = p.subtitulos.isNotEmpty() && calidad(p) != Calidad.Audio
        vista.subtitulos.text = "Subtítulos: ${modelo.subtitulo?.nombre ?: "no"}"
        vista.subtitulos.setOnClickListener {
            val nombres = listOf("Sin subtítulos") + p.subtitulos.map { it.nombre }
            MaterialAlertDialogBuilder(this)
                .setTitle("Subtítulos sobre el video")
                .setSingleChoiceItems(nombres.toTypedArray(), p.subtitulos.indexOf(modelo.subtitulo) + 1) { d, i ->
                    modelo.subtitulo = p.subtitulos.getOrNull(i - 1)
                    mostrarSubtitulos(p)
                    d.dismiss()
                }
                .show()
        }
    }

    private fun descargar(p: Publicacion) {
        val calidad = calidad(p)
        val rango = vista.rango.values.map { it.toInt() }
        val entero = p.segundos?.toInt() ?: 0
        val recorte = if (p.videos == 1 && vista.recortar.isChecked && (rango[0] > 0 || rango[1] < entero)) {
            Recorte(rango[0], rango[1])
        } else null
        Cola.agregar(
            Pedido(
                enlace, calidad,
                conFotos = p.videos == 0 || vista.fotos.isChecked,
                recorte = recorte,
                subtitulo = modelo.subtitulo?.codigo?.takeIf { calidad != Calidad.Audio },
            ),
            p.titulo,
        )
        setResult(RESULT_OK)
        finish()
    }

    companion object {
        private const val ENLACE = "enlace"

        fun intent(context: Context, enlace: String): Intent =
            Intent(context, PreviaActivity::class.java).putExtra(ENLACE, enlace)
    }
}
