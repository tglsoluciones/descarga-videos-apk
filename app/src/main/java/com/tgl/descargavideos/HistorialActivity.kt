package com.tgl.descargavideos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.tgl.descargavideos.databinding.ActivityHistorialBinding
import com.tgl.descargavideos.databinding.FilaHistorialBinding
import java.util.concurrent.Executors

class HistorialActivity : AppCompatActivity() {

    private lateinit var vista: ActivityHistorialBinding
    private val adaptador = Adaptador()
    private val miniaturas = LruCache<String, Bitmap>(60)
    private val hilo = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vista = ActivityHistorialBinding.inflate(layoutInflater)
        setContentView(vista.root)
        vista.root.respetarBarras()
        vista.barra.setNavigationOnClickListener { finish() }
        vista.lista.layoutManager = LinearLayoutManager(this)
        vista.lista.adapter = adaptador
    }

    override fun onResume() {
        super.onResume()
        cargar()
    }

    override fun onDestroy() {
        hilo.shutdownNow()
        super.onDestroy()
    }

    private fun cargar() {
        adaptador.registros = Historial.leer(this)
        adaptador.notifyDataSetChanged()
        vista.vacio.isVisible = adaptador.registros.isEmpty()
    }

    private fun menu(fila: FilaHistorialBinding, r: Registro) {
        val menu = PopupMenu(this, fila.mas)
        menu.menu.add("Abrir").setOnMenuItemClickListener { abrir(r); true }
        menu.menu.add("Compartir").setOnMenuItemClickListener { Compartir.compartir(this, r.archivos); true }
        menu.menu.add("Enviar a WhatsApp").setOnMenuItemClickListener {
            // Si hay que comprimir, el avance se ve en la pantalla principal.
            if (Compartir.whatsapp(this, r.archivos, r.titulo)) finish()
            true
        }
        menu.menu.add("Copiar enlace").setOnMenuItemClickListener { Compartir.copiar(this, r.enlace, "Enlace copiado"); true }
        if (r.descripcion != null) menu.menu.add("Copiar descripción").setOnMenuItemClickListener {
            Compartir.copiar(this, r.descripcion, "Descripción copiada")
            true
        }
        menu.menu.add("Borrar").setOnMenuItemClickListener { borrar(r); true }
        menu.show()
    }

    private fun abrir(r: Registro) = Compartir.abrir(this, r.archivos.first())

    private fun borrar(r: Registro) {
        MaterialAlertDialogBuilder(this)
            .setTitle("¿Borrar del teléfono?")
            .setMessage("Se borra de la galería y de esta lista. No se puede deshacer.")
            .setPositiveButton("Borrar") { _, _ ->
                if (!Historial.borrar(this, r)) {
                    Toast.makeText(this, "Android no dejó borrar el archivo. Bórralo desde la galería.", Toast.LENGTH_LONG).show()
                }
                cargar()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun miniatura(archivo: Archivo): Bitmap? {
        val uri = Uri.parse(archivo.uri)
        return runCatching {
            when {
                Build.VERSION.SDK_INT >= 29 -> contentResolver.loadThumbnail(uri, Size(256, 256), null)
                archivo.tipo == Tipo.FOTO -> contentResolver.openInputStream(uri).use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 })
                }
                archivo.tipo == Tipo.VIDEO -> MediaMetadataRetriever().run {
                    try {
                        setDataSource(this@HistorialActivity, uri)
                        frameAtTime
                    } finally {
                        release()
                    }
                }
                else -> null
            }
        }.getOrNull()
    }

    private inner class Fila(val v: FilaHistorialBinding) : RecyclerView.ViewHolder(v.root)

    private inner class Adaptador : RecyclerView.Adapter<Fila>() {
        var registros = emptyList<Registro>()

        override fun getItemCount() = registros.size

        override fun onCreateViewHolder(padre: ViewGroup, tipo: Int) =
            Fila(FilaHistorialBinding.inflate(LayoutInflater.from(padre.context), padre, false))

        override fun onBindViewHolder(fila: Fila, posicion: Int) {
            val r = registros[posicion]
            val v = fila.v
            v.titulo.text = r.titulo
            v.detalle.text = listOfNotNull(
                Enlaces.red(r.enlace)?.nombre,
                if (r.archivos.size > 1) "${r.archivos.size} archivos" else null,
                Formatter.formatShortFileSize(this@HistorialActivity, r.archivos.sumOf { it.bytes }),
                DateUtils.getRelativeTimeSpanString(r.id),
            ).joinToString(" · ")
            v.root.setOnClickListener { abrir(r) }
            v.mas.setOnClickListener { menu(v, r) }

            val archivo = r.archivos.first()
            v.miniatura.tag = archivo.uri
            v.miniatura.setImageBitmap(miniaturas[archivo.uri])
            if (miniaturas[archivo.uri] == null) hilo.execute {
                val imagen = miniatura(archivo) ?: return@execute
                miniaturas.put(archivo.uri, imagen)
                // La fila pudo pasar a otro registro mientras se cargaba.
                runOnUiThread { if (v.miniatura.tag == archivo.uri) v.miniatura.setImageBitmap(imagen) }
            }
        }
    }
}
