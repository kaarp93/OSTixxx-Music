package cat.gbdsmixxx

import java.io.File

/**
 * Cua feta a mà (com la dels reproductors de música): cançons de qualsevol joc, per clau (`Biblioteca.clauDe`), que sonen abans de continuar amb l'àlbum o la llista
 * (`RadioMotor.llista`), que no es mou de lloc. Fil-segur: la canvia la UI i la llegeix el fil d'àudio. Kotlin pur.
 */
object Cua {
    private val l = ArrayList<String>()
    /** Puja a cada canvi (la UI la mira cada 250 ms, `EstatRepro`). */
    @Volatile var versio = 0; private set
    /** La cançó que sona ha sortit de la cua: «Anterior» torna a la de l'àlbum o la llista. */
    @Volatile var sona = false
    /** Es crida (en el fil que sigui) després de cada canvi. */
    @Volatile var alCanviar: (() -> Unit)? = null
    private fun <T> canvi(f: () -> T): T { val r = synchronized(this) { f().also { versio++ } }; alCanviar?.invoke(); return r }

    @Synchronized fun llista(): List<String> = ArrayList(l)
    fun aContinuacio(claus: List<String>) = canvi { l.addAll(0, claus.filter { it.isNotEmpty() }); Unit }
    fun afegeix(claus: List<String>) = canvi { l.addAll(claus.filter { it.isNotEmpty() }); Unit }
    /** Treu la posició `i` si encara és `clau` (la cua pot haver avançat mentre l'usuari tocava). */
    fun treu(i: Int, clau: String): Boolean = canvi { if (l.getOrNull(i) == clau) { l.removeAt(i); true } else false }
    fun mou(i: Int, d: Int, clau: String): Boolean = canvi { if (l.getOrNull(i) == clau && i + d in l.indices) { l.add(i + d, l.removeAt(i)); true } else false }
    /** Treu les `i` primeres (tocar una cançó de la cua hi salta). */
    fun saltaFins(i: Int, clau: String): Boolean = canvi { if (l.getOrNull(i) == clau) { repeat(i) { l.removeAt(0) }; true } else false }
    fun posa(claus: List<String>) = canvi { l.clear(); l.addAll(claus); Unit }
    fun pren(): String? { if (synchronized(this) { l.isEmpty() }) return null; return canvi { if (l.isEmpty()) null else l.removeAt(0) } }
}

/**
 * Última sessió de reproducció (`files/sessio.bin`, binari atòmic): l'àlbum o la llista amb el seu ordre, la cançó, la cua i el segon. Tot va per claus de cançó, no per
 * número: si la llista ha canviat o la ROM ja no hi és, es recupera el que encara hi ha.
 */
class Sessio(val joc: String, val claus: List<String>, val original: List<String>, val pos: Int, val aleatori: Boolean, val cua: List<String>, val deLaCua: String, val segons: Int) {
    /** La cançó que sonava. */
    val clau: String get() = deLaCua.ifEmpty { claus.getOrNull(pos) ?: "" }

    companion object {
        private val MAGIC = Durable.magic("OXSE")
        private const val VERSIO = 1
        fun desa(f: File, s: Sessio) = Durable.escriuDades(f, MAGIC, VERSIO) { d ->
            fun ll(x: List<String>) { d.writeInt(x.size); for (k in x) Durable.escriuText(d, k) }
            Durable.escriuText(d, s.joc); ll(s.claus); ll(s.original); d.writeInt(s.pos); d.writeBoolean(s.aleatori); ll(s.cua); Durable.escriuText(d, s.deLaCua); d.writeInt(s.segons)
        }
        fun llegeix(f: File): Sessio? = try {
            Durable.llegeixDades(f, MAGIC, VERSIO) { _, d ->
                fun ll(): List<String> { val n = d.readInt(); require(n in 0..1_000_000); return List(n) { Durable.llegeixText(d) } }
                Sessio(Durable.llegeixText(d), ll(), ll(), d.readInt(), d.readBoolean(), ll(), Durable.llegeixText(d), d.readInt())
            }
        } catch (e: Throwable) { null }
    }
}
