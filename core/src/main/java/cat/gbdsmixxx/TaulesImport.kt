package cat.gbdsmixxx

import java.io.File

/**
 * Taules de fitxers importats (`altres_gba.bin`, `spc/index.bin`, `vgm/index.bin`): la primera columna és la clau. Afegir-hi una fila és llegir-modificar-escriure amb pany,
 * i dins d'un lot (`enLot`: una carpeta, «Revisa les carpetes», uns quants fitxers triats) les files s'acumulen i cada taula s'escriu un sol cop al final (abans: la taula
 * sencera, amb `.bak` i dos `fsync`, per cada fitxer). Per si l'app mor a mig lot, també es desen cada `CADA` files.
 */
object TaulesImport {
    private const val CADA = 200
    private class Taula(val bin: File, val files: LinkedHashMap<String, List<String>>) { var pendents = 0 }
    private val obertes = HashMap<String, Taula>()
    private var lots = 0
    /** Hi ha un lot en marxa. */
    val enCurs: Boolean @Synchronized get() = lots > 0

    fun <T> enLot(f: () -> T): T {
        synchronized(this) { lots++ }
        try { return f() } finally { synchronized(this) { lots--; if (lots == 0) try { desa() } finally { obertes.clear() } } }
    }

    /** Les files de la taula, amb les que encara no s'han escrit. */
    @Synchronized fun llegeix(bin: File, txt: File): List<List<String>> = obertes[bin.path]?.files?.values?.toList() ?: DadesBin.taulaAmbMigracio(bin, txt)

    /** Posa una fila al final (si la clau ja hi era, treu la d'abans). */
    @Synchronized fun posa(bin: File, txt: File, fila: List<String>) {
        val t = obertes[bin.path] ?: Taula(bin, LinkedHashMap<String, List<String>>().also { m -> for (r in DadesBin.taulaAmbMigracio(bin, txt)) if (r.isNotEmpty()) { m.remove(r[0]); m[r[0]] = r } })
        t.files.remove(fila[0]); t.files[fila[0]] = fila; t.pendents++
        if (lots > 0) obertes[bin.path] = t
        if (lots == 0 || t.pendents >= CADA) escriu(t)
    }

    /** Buida la taula (neteja demanada per l'usuari). */
    @Synchronized fun buida(bin: File) { obertes.remove(bin.path); DadesBin.escriuTaula(bin, emptyList()) }

    /** Escriu ara el que hi hagi pendent de les taules obertes. */
    @Synchronized fun desa() { var error: Throwable? = null; for (t in obertes.values) if (t.pendents > 0) try { escriu(t) } catch (e: Throwable) { error = e }; error?.let { throw it } }

    private fun escriu(t: Taula) { t.bin.parentFile?.mkdirs(); DadesBin.escriuTaula(t.bin, t.files.values.toList()); t.pendents = 0 }
}
