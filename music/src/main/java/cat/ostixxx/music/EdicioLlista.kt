package cat.ostixxx.music

import cat.gbdsmixxx.App
import cat.gbdsmixxx.Biblioteca
import cat.gbdsmixxx.Emissora
import cat.gbdsmixxx.RadioDades

/**
 * Edició d'una llista de l'usuari (2026-11-29): treure cançons (amb desfer), moure-les i desactivar-les (no sonen, però s'hi queden).
 * A les llistes, l'id d'una cançó és la seva posició a `RadioDades.llistes[k].cancons`. Al fil principal (és on la UI toca `RadioDades`).
 */
object EdicioLlista {
    fun llista(e: Emissora): RadioDades.Llista? = if (e.esLlista) RadioDades.llistes.getOrNull(e.llistaIdx) else null
    fun propia(e: Emissora) = llista(e) != null

    fun inactiva(b: Biblioteca, e: Emissora, id: Int): Boolean {
        val l = llista(e) ?: return false
        return RadioDades.inactives.contains(RadioDades.clauInactiva(l.nom, b.clauDe(e, id)))
    }
    /** Les que sonen: les actives i, si cal, la que s'ha tocat. */
    fun perSonar(b: Biblioteca, e: Emissora, ids: List<Int>, tocada: Int = -1): List<Int> =
        if (!propia(e)) ids else ids.filter { it == tocada || !inactiva(b, e, it) }

    private fun fet(b: Biblioteca) { RadioDades.desa(); b.refaLlistes(); App.versio++ }
    /** El mateix quan han canviat les cançons o l'ordre: si la llista és la que sona, l'ordre que sona també es posa al dia. */
    private fun fet(b: Biblioteca, l: RadioDades.Llista, abans: List<String>) { fet(b); cat.gbdsmixxx.Reprod.llistaCanviada(b, "LLISTA_" + RadioDades.llistes.indexOf(l), abans, l.cancons.toList()) }

    /** Activa o desactiva aquestes cançons. */
    fun posaInactiva(b: Biblioteca, e: Emissora, ids: Collection<Int>, v: Boolean) {
        val l = llista(e) ?: return
        for (id in ids) { val k = RadioDades.clauInactiva(l.nom, b.clauDe(e, id)); if (v) RadioDades.inactives.add(k) else RadioDades.inactives.remove(k) }
        fet(b)
    }

    /** Treu aquestes cançons de la llista; retorna la funció que les hi torna a posar (desfer), o null si no s'ha tret res. */
    fun treu(b: Biblioteca, e: Emissora, ids: Collection<Int>): (() -> Unit)? {
        val l = llista(e) ?: return null
        val abans = l.cancons.toList()
        val treure = ids.filter { it in abans.indices }.toSet()
        if (treure.isEmpty()) return null
        val nova = abans.filterIndexed { i, _ -> i !in treure }
        l.cancons.clear(); l.cancons.addAll(nova); fet(b, l, abans)
        return { if (RadioDades.llistes.contains(l)) { val ara = l.cancons.toList(); l.cancons.clear(); l.cancons.addAll(abans); fet(b, l, ara) } }
    }

    /** Mou la cançó `ids[i]` una posició (`d` = -1 amunt, +1 avall) entre les que es veuen (`ids`). */
    fun mou(b: Biblioteca, e: Emissora, ids: List<Int>, i: Int, d: Int) {
        val l = llista(e) ?: return
        val j = i + d
        if (i !in ids.indices || j !in ids.indices) return
        val a = ids[i]; val c = ids[j]
        if (a !in l.cancons.indices || c !in l.cancons.indices) return
        val abans = l.cancons.toList()
        val x = l.cancons[a]; l.cancons[a] = l.cancons[c]; l.cancons[c] = x
        fet(b, l, abans)
    }

    /** Mou de cop les cançons triades una posició (`d` = -1 amunt, +1 avall); retorna els ids nous de les triades. */
    fun mouTriades(b: Biblioteca, e: Emissora, ids: List<Int>, triades: Set<Int>, d: Int): Set<Int> {
        val l = llista(e) ?: return triades
        val ordre = ids.toMutableList()
        val rang = if (d < 0) ordre.indices else ordre.indices.reversed()
        for (i in rang) {
            val j = i + d
            if (ordre[i] in triades && j in ordre.indices && ordre[j] !in triades) { val x = ordre[i]; ordre[i] = ordre[j]; ordre[j] = x }
        }
        if (ordre == ids) return triades
        // les posicions que es veuen (`ids`, ordenades) reben les cançons en l'ordre nou
        val abans = l.cancons.toList(); val claus = ordre.map { l.cancons[it] }
        val llocs = ids.sorted()
        val noves = HashSet<Int>()
        for ((k, pos) in llocs.withIndex()) { l.cancons[pos] = claus[k]; if (ordre[k] in triades) noves.add(pos) }
        fet(b, l, abans)
        return noves
    }
}
