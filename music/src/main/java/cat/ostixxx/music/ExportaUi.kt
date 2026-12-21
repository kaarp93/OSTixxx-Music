package cat.ostixxx.music

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cat.gbdsmixxx.CadenaEfectes
import cat.gbdsmixxx.EfectesRadio
import cat.gbdsmixxx.Emissora
import cat.gbdsmixxx.ExportaWav
import cat.gbdsmixxx.FilsVius
import cat.gbdsmixxx.RadioMotor
import cat.gbdsmixxx.t
import java.io.File

/** Exportació a WAV d'una cançó de qualsevol consola, en un fil apart (la música pot continuar sonant). Una de sola alhora. */
object ExportaUi {
    /** Segons gravats; -1 = no n'hi ha cap en marxa. */
    var segons by mutableIntStateOf(-1); private set
    @Volatile private var cancela = false
    private val fil = Handler(Looper.getMainLooper())
    fun atura() { cancela = true }

    fun comenca(ctx: Context, uri: Uri, e: Emissora, id: Int, voltes: Int, fos: Int, efectes: Boolean) {
        if (segons >= 0) return
        val app = ctx.applicationContext; segons = 0; cancela = false
        Thread {
            val tmp = File(app.cacheDir, "exporta.wav")
            val msg = try {
                // sintetitzador propi, amb tots els canals (els silenciats del reproductor no compten)
                val si = synchronized(RadioMotor.llocMuts) { val m = RadioMotor.muts; RadioMotor.muts = BooleanArray(16); try { e.crea(id) } finally { RadioMotor.muts = m } }
                si.solo = -1
                // GB, NES i SNES: el bucle l'analitza un altre fil; sense esperar-lo es podria gravar tota la cançó abans de saber on torna a començar
                val t0 = System.nanoTime(); Thread.sleep(100)
                while (FilsVius.analisi.get() > 0 && System.nanoTime() - t0 < 60_000_000_000L && !cancela) Thread.sleep(50)
                val cad = if (efectes) CadenaEfectes(si.taux).also { EfectesRadio.configuraPer(it, e.nom) } else null
                val r = ExportaWav.escriu(si, tmp, voltes, fos, cad) { s -> fil.post { if (segons >= 0) segons = s }; !cancela }
                if (r == null) t("Exportació cancel·lada")
                else {
                    app.contentResolver.openOutputStream(uri, "wt")!!.use { o -> tmp.inputStream().use { it.copyTo(o) } }
                    t("WAV desat") + " (%d:%02d)".format(r.segons / 60, r.segons % 60) + if (r.final == 2) ". " + t("No se sap on fa el bucle: s'ha gravat un temps fix") else ""
                }
            } catch (x: Throwable) { t("No s'ha pogut exportar") + " (" + x.javaClass.simpleName + ")" } finally { tmp.delete() }
            if (cancela) try { android.provider.DocumentsContract.deleteDocument(app.contentResolver, uri) } catch (x: Throwable) { }
            fil.post { segons = -1; android.widget.Toast.makeText(app, msg, android.widget.Toast.LENGTH_LONG).show() }
        }.also { it.isDaemon = true; it.name = "wav"; it.priority = Thread.NORM_PRIORITY - 1 }.start()
    }
}

private val FOSOS = listOf(0, 5, 10)

/** Contingut del full «Exporta a WAV»: voltes, fos final i efectes. */
@Composable
fun PanellWav(e: Emissora, id: Int, nom: String) {
    val ctx = LocalContext.current
    var voltes by remember { mutableIntStateOf(2) }; var fos by remember { mutableIntStateOf(5) }; var fx by remember { mutableStateOf(false) }
    val desa = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-wav")) { u -> if (u != null) ExportaUi.comenca(ctx, u, e, id, voltes, fos, fx) }
    if (ExportaUi.segons >= 0) {
        Tx(t("Exportant...") + " %d:%02d".format(ExportaUi.segons / 60, ExportaUi.segons % 60), Tipus.cos, M.text)
        BotoTonal(t("Cancel·la"), CamiIcones.TANCA, Modifier.fillMaxWidth()) { ExportaUi.atura() }
        return
    }
    Tx(t("Voltes per cançó"), Tipus.etiqueta, M.tenu)
    Segmentat(listOf("×1", "×2", "×3", "×4"), voltes - 1) { voltes = it + 1 }
    Tx(t("Fos final"), Tipus.etiqueta, M.tenu)
    Segmentat(FOSOS.map { if (it == 0) t("No") else "$it s" }, FOSOS.indexOf(fos)) { fos = FOSOS[it] }
    FilaInterruptor(t("Amb els efectes d'ara"), fx, t("Equalitzador, reverb, chorus i limitador, com els tens al reproductor.")) { fx = it }
    BotoPle(t("Exporta a WAV"), CamiIcones.DESCARREGA, Modifier.fillMaxWidth()) { desa.launch(nom.replace(Regex("[\\\\/:*?\"<>|\\n]"), "_").take(100) + ".wav") }
}
