package cat.ostixxx.music

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cat.gbdsmixxx.App
import cat.gbdsmixxx.Biblioteca
import cat.gbdsmixxx.Cua
import cat.gbdsmixxx.Emissora
import cat.gbdsmixxx.RadioDades
import cat.gbdsmixxx.RadioMotor
import cat.gbdsmixxx.Reprod
import cat.gbdsmixxx.Sessio
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * «Continua on eres»: desa la sessió (`Sessio`: àlbum o llista amb l'ordre, cançó, cua i segon) quan canvia la cançó o la cua, en pausa, en aturar i un cop per minut mentre
 * sona, sempre en un fil apart. En obrir l'app no sona res sol: la targeta de l'Inici (o el giny) ho fa tornar tot on era.
 */
object SessioApp {
    private const val LLISTA = "LLISTA:"
    private val exec = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sessio").also { it.isDaemon = true; it.priority = Thread.MIN_PRIORITY } }
    private val fil = Handler(Looper.getMainLooper())
    private val torn = AtomicInteger()
    private var fitxer: File? = null
    /** L'última sessió desada (l'Inici la mostra quan no sona res); null si no n'hi ha cap. */
    var ultima by mutableStateOf<Sessio?>(null); private set
    /** El giny ha demanat continuar i encara no hi havia biblioteca. */
    var demanada by mutableStateOf(false)

    fun inicia(app: Context) {
        fitxer = File(app.filesDir, "sessio.bin")
        exec.execute { val s = Sessio.llegeix(fitxer!!); if (s != null) fil.post { if (ultima == null) ultima = s } }
        RadioMotor.alEstat = { Giny.programa(app); programa() }
        Cua.alCanviar = { programa() }
    }

    /** Desa d'aquí a mig segon (els canvis seguits es desen un sol cop). */
    private fun programa() { val n = torn.incrementAndGet(); exec.schedule({ if (n == torn.get()) desaAra() }, 500, TimeUnit.MILLISECONDS) }
    private fun desaAra() {
        val s = try { captura() } catch (e: Throwable) { null } ?: return          // una llista que s'edita en aquest moment: ja vindrà un altre avís
        try { Sessio.desa(fitxer ?: return, s) } catch (e: Throwable) { }
        fil.post { ultima = s }
    }
    /** Els àlbums, per la clau de dades; les llistes, pel nom (el seu número canvia si se n'esborra una altra). */
    private fun nomDe(e: Emissora) = if (e.esLlista) LLISTA + e.vista else e.clauDades
    private fun emissoraDe(b: Biblioteca, nom: String) = if (nom.startsWith(LLISTA)) b.emissores.firstOrNull { it.esLlista && LLISTA + it.vista == nom } else b.perNom(nom)

    private fun captura(): Sessio? {
        val b = App.bib ?: return null; val l = RadioMotor.llista ?: return null
        val e = b.emissores.firstOrNull { it.nom == l.joc } ?: return null
        val deLaCua = if (Cua.sona) b.emissores.firstOrNull { it.nom == Reprod.joc }?.let { b.clauDe(it, RadioMotor.seqActual) } ?: "" else ""
        return Sessio(nomDe(e), l.ids.map { b.clauDe(e, it) }, if (Pl.aleatori) Pl.ordreOriginal().map { b.clauDe(e, it) } else emptyList(), RadioMotor.pos, Pl.aleatori, Cua.llista(), deLaCua, RadioMotor.segonsActuals.toInt())
    }

    /** La cançó on continuaria: (àlbum, número), o null si ja no és a la biblioteca. */
    fun canco(b: Biblioteca, s: Sessio): Pair<Emissora, Int>? {
        val e = b.perNom(RadioDades.emissoraDe(s.clau)) ?: return null; val id = RadioDades.idDe(s.clau)
        return if (id in e.ids) e to id else null
    }
    fun origen(b: Biblioteca, s: Sessio): Emissora? = emissoraDe(b, s.joc)

    /** Torna a posar la sessió: l'àlbum o la llista en l'ordre que tenia, la cua i la cançó al segon on era. Al fil principal. */
    fun continua(ctx: Context, b: Biblioteca): Boolean {
        val s = ultima ?: return false
        val (ec, idc) = canco(b, s) ?: return false
        val e = emissoraDe(b, s.joc)
        val llocs = HashMap<String, ArrayDeque<Int>>()
        if (e != null) for (id in e.ids) llocs.getOrPut(b.clauDe(e, id)) { ArrayDeque() }.addLast(id)
        fun numeros(claus: List<String>): Pair<List<Int>, Int> {          // els números d'ara i el lloc de la cançó on era
            val q = llocs.mapValues { ArrayDeque(it.value) }; val out = ArrayList<Int>(); var pos = 0
            claus.forEachIndexed { i, k -> if (i == s.pos) pos = out.size; q[k]?.removeFirstOrNull()?.let { out.add(it) } }
            return out to pos.coerceIn(0, maxOf(0, out.size - 1))
        }
        val (ids, pos) = numeros(s.claus)
        if (e == null || ids.isEmpty() || (s.deLaCua.isEmpty() && b.clauDe(e, ids[pos]) != s.clau)) {          // la llista ja no hi és: la cançó amb el seu àlbum
            val tots = cat.gbdsmixxx.cancons(b, ec).let { if (idc in it) it else listOf(idc) }
            Pl.play(ctx, b, ec, tots, tots.indexOf(idc))
        } else {
            Pl.restaura(if (s.aleatori) numeros(s.original).first else ids, s.aleatori)
            if (s.deLaCua.isEmpty()) Reprod.reprodueix(ctx, b, e, ids, pos)
            else {
                RadioMotor.llista = RadioMotor.Llista(ids, { x -> e.crea(x) }, { x -> b.etiq(e, x) }, e.nom); RadioMotor.pos = pos
                Reprod.deLaCua(ctx, s.deLaCua)
            }
        }
        Cua.posa(s.cua.filter { k -> b.perNom(RadioDades.emissoraDe(k)) != null })
        if (s.segons > 3) RadioMotor.cercaS = s.segons.toDouble()
        EstatRepro.sincronitza()
        return true
    }
}
