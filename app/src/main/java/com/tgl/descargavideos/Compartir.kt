package com.tgl.descargavideos

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Abrir, compartir y mandar por WhatsApp lo que ya está guardado. */
object Compartir {
    /** Marca lo que copió la propia app, para no ofrecer descargarlo. */
    const val ETIQUETA = "Descarga Videos"
    private val WHATSAPP = listOf("com.whatsapp" to "WhatsApp", "com.whatsapp.w4b" to "WhatsApp Business")

    /** Los videos y el audio se ven en la app; las fotos, en la galería. */
    fun abrir(a: Activity, archivos: List<Archivo>, titulo: String, enlace: String) {
        val primero = archivos.first()
        if (primero.tipo == Tipo.FOTO) abrirConOtra(a, primero)
        else a.startActivity(ReproductorActivity.intent(a, archivos.filter { it.tipo != Tipo.FOTO }, titulo, enlace))
    }

    fun abrirConOtra(a: Activity, archivo: Archivo) = lanzar(
        a,
        Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(archivo.uri), archivo.tipo.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        "No hay una app para abrirlo",
    )

    fun compartir(a: Activity, archivos: List<Archivo>) =
        lanzar(a, Intent.createChooser(intentDe(archivos), "Compartir"), "No hay con qué compartirlo")

    /**
     * Manda los archivos a WhatsApp. Si es un video que WhatsApp no aceptaría tal cual,
     * primero lo pone en la cola para comprimirlo. Devuelve true si quedó en la cola.
     */
    fun whatsapp(a: Activity, archivos: List<Archivo>, titulo: String): Boolean {
        val pesado = archivos.singleOrNull()?.takeUnless { Editor.sirveParaWhatsapp(a, it) }
        if (pesado != null) {
            Cola.agregarWhatsapp(pesado, titulo)
            DescargaService.empezar(a)
            return true
        }
        abrirWhatsapp(a, archivos)
        return false
    }

    fun abrirWhatsapp(a: Activity, archivos: List<Archivo>) {
        val instaladas = WHATSAPP.filter { (paquete, _) ->
            try {
                a.packageManager.getPackageInfo(paquete, 0)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }
        }
        val enviar = { paquete: String -> lanzar(a, intentDe(archivos).setPackage(paquete), "No se pudo abrir WhatsApp") }
        when (instaladas.size) {
            0 -> compartir(a, archivos)
            1 -> enviar(instaladas.first().first)
            else -> MaterialAlertDialogBuilder(a)
                .setTitle("Enviar con")
                .setItems(instaladas.map { it.second }.toTypedArray()) { _, i -> enviar(instaladas[i].first) }
                .show()
        }
    }

    fun copiar(a: Activity, texto: String, aviso: String) {
        (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText(ETIQUETA, texto))
        Toast.makeText(a, aviso, Toast.LENGTH_SHORT).show()
    }

    private fun intentDe(archivos: List<Archivo>): Intent {
        val uris = archivos.map { Uri.parse(it.uri) }
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        intent.type = archivos.map { it.tipo }.distinct().singleOrNull()?.mime ?: "*/*"
        intent.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun lanzar(a: Activity, intent: Intent, fallo: String) {
        try {
            a.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(a, fallo, Toast.LENGTH_SHORT).show()
        }
    }
}
