package com.tgl.descargavideos

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.tgl.descargavideos.databinding.ActivityConvertirBinding
import org.json.JSONObject
import java.io.IOException
import kotlin.concurrent.thread

/** Deja elegir en qué convertir un video o un audio guardado y cuánto mejorarlo. El original no se toca. */
class ConvertirActivity : AppCompatActivity() {

    private lateinit var vista: ActivityConvertirBinding
    private val archivo by lazy { Archivo.de(JSONObject(intent.getStringExtra(ARCHIVO).orEmpty())) }
    private val titulo by lazy { intent.getStringExtra(TITULO).orEmpty() }
    private var medio: Medio? = null

    private val salidas by lazy {
        mapOf(vista.mp4 to Salida.MP4, vista.mp3 to Salida.MP3, vista.m4a to Salida.M4A, vista.gif to Salida.GIF)
    }
    private val medidas by lazy { mapOf(vista.tam1080 to 1080, vista.tam720 to 720, vista.tam480 to 480) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vista = ActivityConvertirBinding.inflate(layoutInflater)
        setContentView(vista.root)
        vista.root.respetarBarras()
        vista.barra.setNavigationOnClickListener { finish() }
        vista.titulo.text = titulo
        vista.nota.isVisible = archivo.tipo == Tipo.AUDIO
        Miniaturas.poner(vista.miniatura, archivo)
        vista.convertir.isEnabled = false

        thread {
            val m = try {
                Editor.medio(applicationContext, archivo)
            } catch (e: IOException) {
                Log.w("DescargaVideos", "No se pudo abrir para convertir", e)
                null
            }
            runOnUiThread { if (!isDestroyed) mostrar(m) }
        }
    }

    private fun mostrar(m: Medio?) {
        if (m == null || (!m.esVideo && !m.conAudio)) {
            Toast.makeText(this, "Este archivo ya no está o no se puede leer.", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        medio = m
        vista.detalle.text = listOfNotNull(
            if (m.esVideo) "${m.ancho} × ${m.alto}" else null, reloj(m.segundos.toInt()), if (m.conAudio) null else "sin audio",
        ).joinToString(" · ")

        val posibles = Conversion.salidas(m)
        salidas.forEach { (ficha, salida) -> ficha.isVisible = salida in posibles }
        if (salidas[elegida(vista.formatos)] !in posibles) vista.formatos.check(salidas.entries.first { it.value == posibles.first() }.key.id)
        medidas.forEach { (ficha, lineas) ->
            ficha.isVisible = lineas in Conversion.medidas(m)
            ficha.text = if (lineas > m.lineas) "${lineas}p (agrandar)" else "${lineas}p"
        }
        listOf(vista.formatos, vista.tamanos, vista.mejoras, vista.pesos).forEach {
            it.setOnCheckedStateChangeListener { _, _ -> actualizar() }
        }
        vista.volumen.setOnCheckedChangeListener { _, _ -> actualizar() }
        vista.convertir.setOnClickListener { empezar() }
        vista.opciones.isVisible = true
        actualizar()
    }

    private fun elegida(grupo: ChipGroup): Chip? = grupo.findViewById(grupo.checkedChipId)

    private fun conversion(m: Medio): Conversion {
        val salida = salidas[elegida(vista.formatos)] ?: Conversion.salidas(m).first()
        val enlace = intent.getStringExtra(ENLACE).orEmpty()
        val volumen = m.conAudio && salida != Salida.GIF && vista.volumen.isChecked
        if (salida != Salida.MP4) return Conversion(salida, volumen = volumen, enlace = enlace)
        return Conversion(
            salida,
            lineas = medidas[elegida(vista.tamanos)],
            mejora = when (vista.mejoras.checkedChipId) {
                vista.mejoraSuave.id -> Mejora.SUAVE
                vista.mejoraFuerte.id -> Mejora.FUERTE
                else -> Mejora.NO
            },
            liviano = vista.pesoLiviano.isChecked,
            volumen = volumen,
            enlace = enlace,
        )
    }

    private fun actualizar() {
        val m = medio ?: return
        val c = conversion(m)
        vista.zonaVideo.isVisible = c.salida == Salida.MP4
        vista.volumen.isVisible = m.conAudio && c.salida != Salida.GIF
        val sirve = c.cambiaAlgo(m)
        vista.convertir.isEnabled = sirve
        vista.convertir.text = if (c.mejora == Mejora.NO) "Convertir" else "Mejorar"
        vista.aviso.text = when {
            !sirve -> "Este video ya es MP4. Elige otro formato, otro tamaño o una mejora."
            c.salida == Salida.GIF && m.segundos > Conversion.GIF_SEGUNDOS ->
                "El GIF toma los primeros ${Conversion.GIF_SEGUNDOS} segundos y no lleva sonido. El original no se toca."
            c.salida.esAudio -> "Se guarda en tu carpeta Música. El original no se toca."
            c.salida == Salida.GIF -> "El GIF no lleva sonido. El original no se toca."
            else -> "Un video largo puede tardar varios minutos, y más si lo agrandas. Puedes salir de la app mientras tanto. El original no se toca."
        }
    }

    private fun empezar() {
        val m = medio ?: return
        Cola.agregarConversion(archivo, titulo, conversion(m))
        startActivity(MainActivity.empezar(this))
        finish()
    }

    companion object {
        private const val ARCHIVO = "archivo"
        private const val TITULO = "titulo"
        private const val ENLACE = "enlace"

        fun intent(context: Context, archivo: Archivo, titulo: String, enlace: String): Intent =
            Intent(context, ConvertirActivity::class.java)
                .putExtra(ARCHIVO, archivo.aJson().toString()).putExtra(TITULO, titulo).putExtra(ENLACE, enlace)
    }
}
