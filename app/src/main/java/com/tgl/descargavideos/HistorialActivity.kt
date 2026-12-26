package com.tgl.descargavideos

import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.tgl.descargavideos.databinding.ActivityHistorialBinding
import com.tgl.descargavideos.databinding.FilaHistorialBinding

class HistorialActivity : AppCompatActivity() {

    private lateinit var vista: ActivityHistorialBinding
    private val adaptador = Adaptador()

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
        r.archivos.convertible()?.let { a ->
            menu.menu.add("Convertir o mejorar").setOnMenuItemClickListener {
                startActivity(ConvertirActivity.intent(this, a, r.titulo, r.enlace))
                true
            }
        }
        if (r.enlace.isNotEmpty()) menu.menu.add("Copiar enlace").setOnMenuItemClickListener { Compartir.copiar(this, r.enlace, "Enlace copiado"); true }
        if (r.descripcion != null) menu.menu.add("Copiar descripción").setOnMenuItemClickListener {
            Compartir.copiar(this, r.descripcion, "Descripción copiada")
            true
        }
        menu.menu.add("Borrar").setOnMenuItemClickListener { borrar(r); true }
        menu.show()
    }

    private fun abrir(r: Registro) = Compartir.abrir(this, r.archivos, r.titulo, r.enlace)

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
            v.detalle.text = "${r.resumen(this@HistorialActivity)} · ${DateUtils.getRelativeTimeSpanString(r.id)}"
            v.root.setOnClickListener { abrir(r) }
            v.mas.setOnClickListener { menu(v, r) }

            val archivo = r.archivos.first()
            v.nota.isVisible = archivo.tipo == Tipo.AUDIO
            Miniaturas.poner(v.miniatura, archivo)
        }
    }
}
