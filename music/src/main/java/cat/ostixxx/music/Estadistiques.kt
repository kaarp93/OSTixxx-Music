package cat.ostixxx.music

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import cat.gbdsmixxx.App
import cat.gbdsmixxx.Biblioteca
import cat.gbdsmixxx.Comptes
import cat.gbdsmixxx.t

/** Temps escoltat agrupat (Kotlin pur): cada grup amb els seus segons, de més a menys. */
fun sumaPer(dades: List<Triple<String, Int, Int>>, clau: (Triple<String, Int, Int>) -> String): List<Pair<String, Int>> =
    dades.groupBy(clau).map { (k, l) -> k to l.sumOf { it.third } }.sortedByDescending { it.second }

fun textTemps(s: Int): String = if (s >= 3600) "${s / 3600} h ${s % 3600 / 60} min" else if (s >= 60) "${s / 60} min" else "$s s"

/** Una fila amb el nom, el temps i una barra proporcional al més escoltat. */
@Composable
private fun FilaTemps(nom: String, s: Int, max: Int) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) { Tx(nom, Tipus.cos, M.text, Modifier.weight(1f).padding(end = 8.dp)); Tx(textTemps(s), Tipus.etiqueta, M.tenu) }
        Box(Modifier.fillMaxWidth().padding(top = 4.dp).height(6.dp).clip(CircleShape).background(M.supAlta)) {
            Box(Modifier.fillMaxWidth((s.toFloat() / maxOf(1, max)).coerceIn(0.01f, 1f)).height(6.dp).clip(CircleShape).background(M.accent))
        }
    }
}

/** Ajustos > «Temps escoltat»: total, per consola, per joc (els 10 primers) i per mes (els 6 últims). */
@Composable
fun BlocEstadistiques(b: Biblioteca?) {
    var tot by remember { mutableIntStateOf(0) }
    val totes = remember(b, App.versio, Comptes.versio) { try { Comptes.temps() } catch (e: Throwable) { emptyList() } }
    if (totes.isEmpty()) { Tx(t("Encara no hi ha dades: es compta a partir d'ara."), Tipus.cos, M.tenu, linies = 2); return }
    val c = java.util.Calendar.getInstance(); val mesAra = c.get(java.util.Calendar.YEAR) * 100 + c.get(java.util.Calendar.MONTH) + 1
    Segmentat(listOf(t("Aquest mes"), t("Tot")), tot) { tot = it }
    val dades = remember(totes, tot) { if (tot == 1) totes else totes.filter { it.second == mesAra } }
    val altres = t("Fora de la biblioteca")
    val consoles = remember(dades, b) { sumaPer(dades) { d -> b?.perNom(d.first)?.let { nomConsola(consolaDe(it)) } ?: altres } }
    val jocs = remember(dades, b) { sumaPer(dades) { d -> b?.perNom(d.first)?.let { titolAlbum(it) } ?: altres } }
    Tx(textTemps(dades.sumOf { it.third }), Tipus.display, M.text)
    if (consoles.isNotEmpty()) Tx(t("Per consola"), Tipus.etiqueta, M.tenu)
    for ((n, s) in consoles) FilaTemps(n, s, consoles[0].second)
    if (jocs.isNotEmpty()) Tx(t("Per joc"), Tipus.etiqueta, M.tenu)
    for ((n, s) in jocs.take(10)) FilaTemps(n, s, jocs[0].second)
    if (tot == 1) {
        val mesos = remember(totes) { totes.groupBy { it.second }.map { (m, l) -> m to l.sumOf { it.third } }.sortedByDescending { it.first }.take(6) }
        Tx(t("Per mes"), Tipus.etiqueta, M.tenu)
        val max = mesos.maxOf { it.second }
        for ((m, s) in mesos) FilaTemps("%02d/%d".format(m % 100, m / 100), s, max)
    }
}
