package cat.ostixxx.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cat.gbdsmixxx.App
import cat.gbdsmixxx.Biblioteca
import cat.gbdsmixxx.RadioDades
import cat.gbdsmixxx.cancons
import cat.gbdsmixxx.t

/** Menú de mantenir premut un àlbum o una llista (2026-11-29): reprodueix, aleatori, obre, afegeix totes les cançons a una llista i amaga el joc. */
@Composable
fun MenuAlbumArrel(b: Biblioteca) {
    val nav = LocalNav.current
    if (!nav.te(EstatNav.MENU_ALBUM)) return
    val nom = nav.menuAlbum ?: return
    val e = remember(b, nom, App.versio, LlistaTop.versio) { b.emissores.firstOrNull { it.nom == nom } } ?: return
    val ctx = LocalContext.current
    var mode by remember(nom) { mutableIntStateOf(0) }                // 0 opcions, 1 triar llista, 2 llista nova
    var titol by remember(nom) { mutableStateOf("") }
    val ids = remember(b, e, App.versio) { EdicioLlista.perSonar(b, e, cancons(b, e)) }
    val claus = remember(b, e, ids) { ids.map { b.clauDe(e, it) }.filter { it.isNotEmpty() } }
    fun tanca() = nav.tancaMenuAlbum()
    fun afegeix(l: RadioDades.Llista) { for (k in claus) if (k !in l.cancons) l.cancons.add(k); RadioDades.desa(); b.refaLlistes(); App.versio++; tanca() }
    when (mode) {
        1 -> Full(t("Afegeix a una llista"), { tanca() }) {
            for (l in RadioDades.llistes) FilaOpcio(CamiIcones.NOTA, l.vista) { afegeix(l) }
            FilaOpcio(CamiIcones.AFEGEIX, t("Nova llista")) { mode = 2 }
        }
        2 -> Full(t("Nova llista"), { tanca() }) {
            Camp(titol, t("Nom de la llista")) { titol = it }
            BotoPle(t("D'acord"), CamiIcones.FET, Modifier.fillMaxWidth()) {
                if (titol.isNotBlank()) { val l = RadioDades.Llista(titol.trim(), mutableListOf()); RadioDades.llistes.add(l); afegeix(l) }
            }
        }
        else -> Full(titolAlbum(e), { tanca() }) {
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Portada(e, Modifier.size(48.dp), Formes.petita)
                Tx(ids.size.toString() + " " + t("cançons"), Tipus.etiqueta, M.tenu, Modifier.weight(1f))
            }
            if (ids.isNotEmpty()) {
                FilaOpcio(CamiIcones.PLAY, t("Reprodueix")) { Pl.aleatori = false; Pl.play(ctx, b, e, ids, 0); tanca() }
                FilaOpcio(CamiIcones.ALEATORI, t("Aleatori")) { Pl.aleatori = true; Pl.play(ctx, b, e, ids, ids.indices.random()); tanca() }
            }
            if (claus.isNotEmpty()) FilaOpcio(CamiIcones.CUA, t("Afegeix a la cua")) { Pl.aLaCua(ctx, claus, false); tanca() }
            FilaOpcio(CamiIcones.BIBLIOTECA, t("Obre")) { tanca(); nav.obreAlbum(e.nom) }
            if (claus.isNotEmpty()) FilaOpcio(CamiIcones.LLISTA_AFEGEIX, t("Afegeix a una llista")) { mode = 1 }
            if (!e.esLlista && claus.isNotEmpty()) FilaOpcio(CamiIcones.AMAGA, t("Amaga el joc"), M.error) {
                RadioDades.ocults.addAll(claus); RadioDades.desa(); b.refaLlistes(); App.versio++; tanca()
                android.widget.Toast.makeText(ctx, t("Es pot tornar a mostrar a Ajustos > Mostra les ocultes"), android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
}
