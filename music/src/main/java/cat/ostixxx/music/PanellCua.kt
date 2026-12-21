package cat.ostixxx.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cat.gbdsmixxx.Biblioteca
import cat.gbdsmixxx.Cua
import cat.gbdsmixxx.RadioDades
import cat.gbdsmixxx.RadioMotor
import cat.gbdsmixxx.t

/** «Joc - Cançó» d'una clau (per a les files de la cua). */
fun nomDeClau(b: Biblioteca, clau: String): String {
    val e = b.perNom(RadioDades.emissoraDe(clau)) ?: return clau
    return b.etiq(e, RadioDades.idDe(clau)) + " · " + titolAlbum(e)
}

/** Fila de la cua: tocar-la hi salta; fletxes per moure-la i ✕ per treure-la. */
@Composable
private fun FilaCua(nom: String, amunt: (() -> Unit)?, avall: (() -> Unit)?, treu: () -> Unit, toc: () -> Unit) {
    Row(Modifier.fillMaxWidth().superficie(M.supAlta, RoundedCornerShape(Formes.mitjana)).premsable(0.98f) { toc() }.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Tx(nom, Tipus.cos, M.text, Modifier.weight(1f), 2)
        BotoIcona(CamiIcones.AMUNT, { amunt?.invoke() }, mida = 40.dp, icona = 20.dp, color = if (amunt == null) M.contorn else M.tenu, desc = t("Mou amunt"))
        BotoIcona(CamiIcones.BAIX, { avall?.invoke() }, mida = 40.dp, icona = 20.dp, color = if (avall == null) M.contorn else M.tenu, desc = t("Mou avall"))
        BotoIcona(CamiIcones.TANCA, treu, mida = 40.dp, icona = 20.dp, color = M.tenu, desc = t("Treu de la cua"))
    }
}

/**
 * Full «Cua»: primer les cançons que hi ha posat l'usuari (de qualsevol joc) i després les que venen de l'àlbum o la llista, en l'ordre que sonaran (les 50 primeres).
 * Totes es poden moure i treure; treure'n una de l'àlbum o la llista només la treu d'aquesta reproducció.
 */
@Composable
fun PanellCua(b: Biblioteca) {
    var v by remember { mutableIntStateOf(0) }
    EstatRepro.cua; EstatRepro.seq; v.let { }
    val ma = Cua.llista()
    if (ma.isNotEmpty()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tx(t("A la cua"), Tipus.etiqueta, M.tenu, Modifier.weight(1f))
            Xip(t("Buida"), false, CamiIcones.ESBORRA) { Cua.posa(emptyList()); v++ }
        }
        for ((i, k) in ma.withIndex()) FilaCua(nomDeClau(b, k), if (i > 0) ({ Cua.mou(i, -1, k); v++ }) else null, if (i < ma.size - 1) ({ Cua.mou(i, 1, k); v++ }) else null, { Cua.treu(i, k); v++ }) { if (Cua.saltaFins(i, k)) Pl.salta(1); v++ }
    }
    val l = RadioMotor.llista; val e = l?.let { x -> b.emissores.firstOrNull { it.nom == x.joc } }
    val n = l?.ids?.size ?: 0
    if (l != null && e != null && n > 1) {
        val pos = RadioMotor.pos
        Tx(t("Després, de") + " " + titolAlbum(e), Tipus.etiqueta, M.tenu, Modifier.padding(top = 6.dp))
        val seg = (1 until minOf(n, 51)).map { (pos + it).mod(n) }
        for ((j, k) in seg.withIndex()) {
            val id = l.ids[k]
            val nom = remember(b, e, id, cat.gbdsmixxx.App.versio) { if (e.esLlista) nomDeClau(b, b.clauDe(e, id)) else b.etiq(e, id) }
            FilaCua(nom, if (j > 0) ({ Pl.mouSeguent(id, k, seg[j - 1]); v++ }) else null, if (j < seg.size - 1) ({ Pl.mouSeguent(id, k, seg[j + 1]); v++ }) else null, { Pl.treuSeguent(id, k); v++ }) { Pl.salta(j + 1); v++ }
        }
        if (n > 51) Tx("+ " + (n - 51) + " " + t("cançons"), Tipus.petit, M.tenu)
    } else if (ma.isEmpty()) Tx(t("Cap cançó"), Tipus.cos, M.tenu)
}

private val MINUTS = listOf(15, 30, 60)

/** Full «Temporitzador»: 15, 30 o 60 minuts, o el final de la cançó; el volum baixa a poc a poc abans d'aturar-se. */
@Composable
fun PanellDormir() {
    val min = EstatRepro.dormMin
    Tx(if (min > 0) t("La música s'aturarà d'aquí a {n} min").replace("{n}", "$min") else if (EstatRepro.dormFinal) t("La música s'aturarà en acabar aquesta cançó") else t("El volum baixa a poc a poc i la música s'atura."), Tipus.cos, M.tenu, linies = 3)
    for (m in MINUTS) FilaOpcio(CamiIcones.LLUNA, "$m min") { RadioMotor.dormFinal = false; RadioMotor.dormAl = android.os.SystemClock.elapsedRealtime() + m * 60_000L; EstatRepro.sincronitza() }
    FilaOpcio(CamiIcones.LLUNA, t("Final de la cançó"), if (EstatRepro.dormFinal) M.accent else M.text) { RadioMotor.dormAl = 0L; RadioMotor.dormFinal = true; EstatRepro.sincronitza() }
    if (min > 0 || EstatRepro.dormFinal) FilaOpcio(CamiIcones.TANCA, t("Desactiva el temporitzador")) { RadioMotor.dormAl = 0L; RadioMotor.dormFinal = false; EstatRepro.sincronitza() }
}

private val FOSES = listOf(0, 2, 4, 8)

/** Fos encreuat entre cançons (Ajustos > Reproducció i pestanya Bucles); desactivat per defecte. */
@Composable
fun OpcioFosa() {
    var f by remember { mutableIntStateOf(RadioMotor.fosa) }
    Tx(t("Fos entre cançons"), Tipus.etiqueta, M.tenu)
    Segmentat(FOSES.map { if (it == 0) t("No") else "$it s" }, FOSES.indexOf(f).coerceAtLeast(0)) { i -> f = FOSES[i]; RadioMotor.fosa = f; cat.gbdsmixxx.App.env.putInt("fosa", f) }
}
