package cat.ostixxx.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cat.gbdsmixxx.App
import cat.gbdsmixxx.t

/**
 * Explicació del primer ús (2026-11-29), en tres passos: com s'hi afegeixen jocs, per què un joc pot no sonar i què hi ha a Ajustos. Surt una sola vegada
 * (`benvinguda`); substitueix l'avís inicial antic (`avis_inicial`), que es dona per vist.
 */
@Composable
fun Benvinguda() {
    var obert by remember { mutableStateOf(App.env.int("benvinguda", 0) == 0) }
    if (!obert) return
    var pas by remember { mutableIntStateOf(0) }
    fun tanca() { App.env.putInt("benvinguda", 1); App.env.putInt("avis_inicial", 1); obert = false }
    val passos = listOf(
        t("Com s'hi afegeixen jocs") to t("Ves a Ajustos > Biblioteca i toca «Importa carpeta» o «Importa fitxers», i tria on tens les ROM."),
        t("Per què un joc no sona") to t("Cada joc porta el seu motor de so i l'app només en reconeix alguns. Si un joc no surt o sona malament, encara no té driver: a Ajustos > Avançat el pots analitzar."),
        t("Ajustos") to t("A Bàsic hi ha el tema, les voltes de cada cançó, la biblioteca, la còpia de seguretat i les portades. A Avançat, la resta: visualitzador, freqüència, analitzador i proves."),
    )
    val (titol, text) = passos[pas]
    Full(titol, { tanca() }) {
        Tx(text, Tipus.cos, M.text, linies = 6)
        Tx("${pas + 1} / ${passos.size}", Tipus.petit, M.tenu)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BotoTonal(t("Omet"), null, Modifier.weight(1f)) { tanca() }
            if (pas + 1 < passos.size) BotoPle(t("Següent"), CamiIcones.SEGUENT, Modifier.weight(1f)) { pas++ }
            else BotoPle(t("Comença"), CamiIcones.FET, Modifier.weight(1f)) { tanca() }
        }
    }
}
