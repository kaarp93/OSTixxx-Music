package cat.ostixxx.music

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cat.gbdsmixxx.Biblioteca
import cat.gbdsmixxx.Emissora
import cat.gbdsmixxx.RadioMotor
import cat.gbdsmixxx.Reprod

/** Reproducció amb aleatori: en activar-lo la llista es barreja (la cançó que sona es queda la primera) i en desactivar-lo torna a l'ordre original. (Abans era a Tema.kt; sense canvis.) */
object Pl {
    var aleatori by mutableStateOf(false)
    private var original: List<Int> = emptyList()

    fun play(ctx: android.content.Context, b: Biblioteca, e: Emissora, ids: List<Int>, pos: Int) {
        original = ids
        if (aleatori && ids.isNotEmpty()) Reprod.reprodueix(ctx, b, e, listOf(ids[pos]) + ids.filterIndexed { i, _ -> i != pos }.shuffled(), 0)
        else Reprod.reprodueix(ctx, b, e, ids, pos)
        EstatRepro.sincronitza()          // la UI ho veu a l'instant (no al cap de 250 ms)
    }

    fun alterna() {
        aleatori = !aleatori
        val l = RadioMotor.llista ?: return
        val actual = l.ids.getOrNull(RadioMotor.pos) ?: return
        val nova = if (aleatori) listOf(actual) + l.ids.filter { it != actual }.shuffled() else original.takeIf { it.contains(actual) } ?: l.ids
        RadioMotor.llista = RadioMotor.Llista(nova, l.crea, l.etiqueta, l.joc)
        RadioMotor.pos = nova.indexOf(actual)
    }
    fun ordreOriginal(): List<Int> = original
    /** Sessió recuperada: l'ordre d'abans de barrejar i l'aleatori. */
    fun restaura(orig: List<Int>, aleat: Boolean) { original = orig; aleatori = aleat }

    /** Intercanvia dues cançons que encara han de sonar (`k` i `j`: llocs a l'ordre que sona); no fa res si l'ordre ha canviat mentrestant. */
    fun mouSeguent(id: Int, k: Int, j: Int) {
        val l = RadioMotor.llista ?: return
        if (l.ids.getOrNull(k) != id || j !in l.ids.indices || k == RadioMotor.pos || j == RadioMotor.pos) return
        RadioMotor.llista = RadioMotor.Llista(l.ids.toMutableList().also { java.util.Collections.swap(it, k, j) }, l.crea, l.etiqueta, l.joc)
    }
    /** Treu una cançó de l'ordre que sona (no de l'àlbum ni de la llista). */
    fun treuSeguent(id: Int, k: Int) {
        val l = RadioMotor.llista ?: return
        if (l.ids.getOrNull(k) != id || k == RadioMotor.pos) return
        RadioMotor.llista = RadioMotor.Llista(l.ids.toMutableList().also { it.removeAt(k) }, l.crea, l.etiqueta, l.joc)
        if (k < RadioMotor.pos) RadioMotor.pos--
    }

    /** Posa cançons a la cua (`ja` = a continuació); si no sona res, comencen a sonar. */
    fun aLaCua(ctx: android.content.Context, claus: List<String>, ja: Boolean) {
        if (claus.isEmpty()) return
        val sona = RadioMotor.sonant
        if (ja) cat.gbdsmixxx.Cua.aContinuacio(claus) else cat.gbdsmixxx.Cua.afegeix(claus)
        if (!sona) { cat.gbdsmixxx.Cua.pren()?.let { Reprod.deLaCua(ctx, it) }; EstatRepro.sincronitza() }
        else android.widget.Toast.makeText(ctx, cat.gbdsmixxx.t(if (ja) "Sonarà a continuació" else "Afegida a la cua"), android.widget.Toast.LENGTH_SHORT).show()
        EstatRepro.sincronitza()
    }

    /** Posa o treu una cançó de les preferides, amb la llista que sona al dia si és aquesta. */
    fun preferida(b: Biblioteca, clau: String) {
        val abans = cat.gbdsmixxx.RadioDades.preferides()?.cancons?.toList() ?: emptyList()
        val k = cat.gbdsmixxx.RadioDades.llistes.indexOfFirst { it.nom == cat.gbdsmixxx.RadioDades.PREFERIDES }
        cat.gbdsmixxx.RadioDades.alternaPreferida(clau)
        b.refaLlistes()
        if (k >= 0) Reprod.llistaCanviada(b, "LLISTA_$k", abans, cat.gbdsmixxx.RadioDades.preferides()?.cancons?.toList() ?: emptyList())
        cat.gbdsmixxx.App.versio++; EstatRepro.sincronitza()
    }

    fun playPausa() { if (RadioMotor.sonant) { if (RadioMotor.pausat) RadioMotor.represa() else RadioMotor.pausa() }; EstatRepro.sincronitza() }
    fun salta(d: Int) { if (RadioMotor.sonant) RadioMotor.salta(d); EstatRepro.sincronitza() }
    fun atura() { RadioMotor.atura(); EstatRepro.sincronitza() }
}
