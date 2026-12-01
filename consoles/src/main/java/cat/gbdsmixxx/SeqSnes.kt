package cat.gbdsmixxx

/**
 * Seqüència de passos d'un driver de SNES (2026-12-01, `seq=` d'`AUTO_SNES`): per als motors que no es fan sonar amb un sol codi, p. ex. Illusion of Time (Quintet):
 * puja el motor amb una rutina del joc, el posa en mode de càrrega pel port 0, posa l'adreça de la cançó (a la ROM) a la RAM, la puja amb una altra rutina i la fa sonar.
 * Tot ho fa el codi del joc sobre les dades de la ROM; el driver només en diu l'ordre. Es desa com a triplets (op, p1, p2):
 *  - `i` (IPL, 0): l'SPC700 nou arriba a la seva ROM d'arrencada;
 *  - `c<adr>[/axvj][=<A>]` (CRIDA, 1): JSL a la rutina (`j`: JSR, una subrutina que torna amb RTS dins del seu banc); `a` = A de 16 bits, `x` = X/Y de 16 bits, `v` = A = codi de la cançó, `h` = A = segon byte del codi (codi = grup × 256 + cançó), `=<A>` = A fix (hex);
 *  - `p<port><valor>` (PORT, 2): un valor (2 xifres hex) a un port (1 xifra);
 *  - `w<mostres>` (ESPERA, 3): l'SPC700 sol, en decimal;
 *  - `r<adr>` (RAM, 4): el codi de la cançó (24 bits, little endian) a la WRAM del banc $7E;
 *  - `m<adr>=<valor>` (BYTE, 5): un byte fix (hex) a la WRAM del banc $7E (paràmetres que el joc hi deixa, p. ex. Mystic Quest a $0600-$0603);
 *  - `b<taula>,<base>[,<n>]` (REC, 10, 11): carrega a la RAM de l'SPC700 el recurs `n` (o el del codi) d'una taula de la ROM: entrades de 3 bytes (paraula + banc) relatives a
 *    `base` (adreces SNES); al recurs, blocs «mida (2), destí (2), dades» fins a mida 0 (Super Street Fighter II: taula i base $D58000). Les dades són a la ROM tal qual;
 *  - `u<taula>,<base>,<ordre>[,<n>]` (PUJA, 13, 14): el mateix recurs, però pujat pels ports com ho fa el joc: l'ordre (p. ex. F9/FA) al port 0, esperar BB AA i el
 *    protocol de la ROM d'arrencada (CC, comptador, mida 0 = adreça on continua); és el carregador del mateix motor (Super Street Fighter II, C0:0A9B);
 *  - `k<pos>,<destí>,<mida>` (COPIA, 15): copia `mida` bytes de la ROM (posició al fitxer, sense capçalera) a la RAM de l'SPC700 (mostres que el joc puja amb el seu codi);
 *  - `e<adr>` (ARRENCA, 12): arrenca el programa de so a l'adreça (`SnesSpc.arrenca`) i deixa que s'iniciï;
 *  - `D<banc>` (DBR, 16): banc de dades (hex) de la crida següent;
 *  - `x<X>:<Y>` (REGS, 9): X i Y (hex) de la crida següent;
 *  - `n<adr>` (NUM, 8): el byte baix del codi a la WRAM del banc $7E (el joc hi deixa el número de cançó);
 *  - `v<valor>` (VOL, 7): volum fix (hex, 1-7F) de totes les veus al DSP (el motor el calcula d'un estat del joc que el driver no té; Tales of Phantasia);
 *  - `s<adr>=<valor>` (SPC, 6): un byte fix (hex) a la RAM de l'SPC700 (estat del motor que el joc hi deixa, p. ex. el volum, fix per a cada joc).
 */
object SeqSnes {
    const val IPL = 0; const val CRIDA = 1; const val PORT = 2; const val ESPERA = 3; const val RAM = 4; const val BYTE = 5; const val SPC = 6; const val VOL = 7; const val NUM = 8; const val REGS = 9; const val REC = 10; const val REC_V = 11; const val ARRENCA = 12; const val PUJA = 13; const val PUJA_V = 14; const val COPIA = 15; const val DBR = 16

    /** Text (`i;c82908E/x;w8000;p0F0`) -> triplets. Llença si no s'entén. */
    fun llegeix(t: String): IntArray {
        val o = ArrayList<Int>()
        for (p in t.split(";").map { it.trim() }.filter { it.isNotEmpty() }) {
            when (p[0]) {
                'i' -> o.addAll(listOf(IPL, 0, 0))
                'c' -> { val q = p.substring(1).substringBefore('='); val adr = q.substringBefore('/').toInt(16); val f = q.substringAfter('/', "")
                    val fix = p.substringAfter('=', "").takeIf { it.isNotEmpty() }?.toInt(16)
                    o.addAll(listOf(CRIDA, adr, (if ('a' in f) 1 else 0) or (if ('x' in f) 2 else 0) or (if ('v' in f) 4 else 0) or (if ('h' in f) 16 else 0) or (if ('j' in f) 32 else 0) or (if (fix != null) 8 or ((fix and 0xFFFF) shl 8) else 0))) }
                'p' -> o.addAll(listOf(PORT, p.substring(1, 2).toInt(16), p.substring(2).toInt(16)))
                'w' -> o.addAll(listOf(ESPERA, p.substring(1).toInt(), 0))
                'r' -> o.addAll(listOf(RAM, p.substring(1).toInt(16), 0))
                'b' -> { val q = p.substring(1).split(","); val t = q[0].toInt(16); val b = q[1].toInt(16)
                    if (q.size > 2) o.addAll(listOf(REC, t, b, REC, q[2].toInt(16), 0)) else o.addAll(listOf(REC_V, t, b)) }
                'u' -> { val q = p.substring(1).split(","); val t = q[0].toInt(16); val b = q[1].toInt(16); val c = q[2].toInt(16)
                    if (q.size > 3) o.addAll(listOf(PUJA, t, b, PUJA, c, q[3].toInt(16))) else o.addAll(listOf(PUJA_V, t, b, PUJA_V, c, 0)) }
                'D' -> o.addAll(listOf(DBR, p.substring(1).toInt(16), 0))
                'k' -> { val q = p.substring(1).split(","); o.addAll(listOf(COPIA, q[0].toInt(16), q[1].toInt(16), COPIA, q[2].toInt(16), 0)) }
                'e' -> o.addAll(listOf(ARRENCA, p.substring(1).toInt(16), 0))
                'x' -> o.addAll(listOf(REGS, p.substring(1).substringBefore(':').toInt(16), p.substringAfter(':', "0").toInt(16)))
                'n' -> o.addAll(listOf(NUM, p.substring(1).toInt(16), 0))
                'v' -> o.addAll(listOf(VOL, p.substring(1).toInt(16), 0))
                's' -> o.addAll(listOf(SPC, p.substring(1).substringBefore('=').toInt(16), p.substringAfter('=').toInt(16)))
                'm' -> o.addAll(listOf(BYTE, p.substring(1).substringBefore('=').toInt(16), p.substringAfter('=').toInt(16)))
                else -> throw IllegalArgumentException("pas desconegut: $p")
            }
        }
        return o.toIntArray()
    }

    /** Per a proves: rep el bus de cada execució (per mirar-ne la WRAM o els ports). */
    @JvmField var alBus: ((SnesPrincipal) -> Unit)? = null

    /** Recurs `n` de la taula (vegeu `b`) copiat a la RAM de l'SPC700. */
    fun carregaRecurs(rom: RomSnes, spc: SnesSpc, taula: Int, base: Int, n: Int) {
        val ft = rom.fitxer(taula shr 16, taula and 0xFFFF); val fb = rom.fitxer(base shr 16, base and 0xFFFF)
        if (ft < 0 || fb < 0 || ft + 3 * n + 2 >= rom.d.size) return
        val w = (rom.d[ft + 3 * n].toInt() and 255) or ((rom.d[ft + 3 * n + 1].toInt() and 255) shl 8); val bk = rom.d[ft + 3 * n + 2].toInt() and 255
        var q = fb + w + (bk shl 16)
        repeat(64) {
            if (q + 4 > rom.d.size) return
            val ln = (rom.d[q].toInt() and 255) or ((rom.d[q + 1].toInt() and 255) shl 8); val ds = (rom.d[q + 2].toInt() and 255) or ((rom.d[q + 3].toInt() and 255) shl 8)
            if (ln == 0 || q + 4 + ln > rom.d.size) return
            for (j in 0 until ln) spc.ram[(ds + j) and 0xFFFF] = rom.d[q + 4 + j]
            q += 4 + ln
        }
    }

    /** Posició al fitxer del recurs `n` de la taula, o -1. */
    private fun posRecurs(rom: RomSnes, taula: Int, base: Int, n: Int): Int {
        val ft = rom.fitxer(taula shr 16, taula and 0xFFFF); val fb = rom.fitxer(base shr 16, base and 0xFFFF)
        if (ft < 0 || fb < 0 || ft + 3 * n + 2 >= rom.d.size) return -1
        val w = (rom.d[ft + 3 * n].toInt() and 255) or ((rom.d[ft + 3 * n + 1].toInt() and 255) shl 8); val bk = rom.d[ft + 3 * n + 2].toInt() and 255
        val q = fb + w + (bk shl 16); return if (q in rom.d.indices) q else -1
    }
    /** Fa avançar l'SPC700 fins que `cond` (o un límit de passos). */
    private fun espera(spc: SnesSpc, cond: () -> Boolean): Boolean { var n = 0; while (!cond()) { spc.provaPas(); if (++n > 2_000_000) return false }; return true }
    /** Protocol de la ROM d'arrencada fet pel driver (com C0:0A9B de Super Street Fighter II): ordre, BB AA, blocs amb CC i comptador, i el bloc de mida 0 amb l'adreça final. */
    fun pujaPerPorts(rom: RomSnes, spc: SnesSpc, taula: Int, base: Int, n: Int, ordre: Int): Boolean {
        var q = posRecurs(rom, taula, base, n); if (q < 0) return false
        val d = rom.d; fun u16(o: Int) = (d[o].toInt() and 255) or ((d[o + 1].toInt() and 255) shl 8)
        // el motor diu que és lliure amb el port 2 = 01 (C0:0ABF, $1D6B); llavors l'ordre i espera BB AA
        if (ordre != 0) { espera(spc) { spc.llegeixPort(2) == 1 }; spc.escriuPort(0, ordre) }
        if (!espera(spc) { spc.llegeixPort(0) == 0xAA && spc.llegeixPort(1) == 0xBB }) return false
        var kick = 0xCC
        while (true) {
            val ln = u16(q); val ds = u16(q + 2); q += 4
            spc.escriuPort(2, ds and 255); spc.escriuPort(3, ds shr 8); spc.escriuPort(1, if (ln == 0) 0 else 1); spc.escriuPort(0, kick)
            val k0 = kick; if (!espera(spc) { spc.llegeixPort(0) == k0 }) return false
            if (ln == 0) { espera(spc) { spc.llegeixPort(2) == 1 }; return true }          // C0:0B4A: fins que el motor torna (port 2 = 01)
            for (j in 0 until ln) { spc.escriuPort(1, d[q + j].toInt() and 255); spc.escriuPort(0, j and 255); val jj = j and 255; if (!espera(spc) { spc.llegeixPort(0) == jj }) return false }
            q += ln; kick = ((ln - 1) and 255) + 3; if (kick and 255 == 0) kick += 1; kick = kick and 255
        }
    }

    /** Executa la seqüència sobre un SPC700 nou. Fals si una crida no torna. */
    fun executa(seq: IntArray, spc: SnesSpc, rom: RomSnes, codi: Int): Boolean {
        val bus = SnesPrincipal(rom, spc); val cpu = Cpu65816(bus); val buf = ShortArray(2048)
        alBus?.invoke(bus)
        var k = 0; var xs = 0; var ys = 0; var db = 0
        while (k + 2 < seq.size) {
            val op = seq[k]; val p1 = seq[k + 1]; val p2 = seq[k + 2]; k += 3
            when (op) {
                IPL -> repeat(100_000) { spc.provaPas() }
                CRIDA -> {
                    val av = if (p2 and 4 != 0) codi else if (p2 and 16 != 0) (codi shr 8) and 255 else if (p2 and 8 != 0) (p2 shr 8) and 0xFFFF else 0
                    if (p2 and 32 != 0) cpu.cridaCurta(p1, av) else cpu.crida(p1, av)
                    cpu.a = av and (if (p2 and 1 != 0) 0xFFFF else 0xFF); cpu.x = xs; cpu.y = ys; cpu.dbr = db; xs = 0; ys = 0; db = 0
                    if (p2 and 1 != 0) cpu.fm = false; if (p2 and 2 != 0) cpu.fx = false
                    if (cpu.fx) { cpu.x = cpu.x and 255; cpu.y = cpu.y and 255 }
                    var n = 0; var acc = 0.0
                    while (!cpu.tornat && n < 20_000_000) { cpu.pas(); n++; acc += 0.4; while (acc >= 1.0) { spc.provaPas(); acc -= 1.0 } }
                    if (!cpu.tornat) return false
                }
                PORT -> spc.escriuPort(p1 and 3, p2 and 255)
                ESPERA -> { var f = 0; while (f < p1) { val q = minOf(1024, p1 - f); spc.executa(buf, q); f += q } }
                BYTE -> bus.wr(0x7E0000 or (p1 and 0xFFFF), p2 and 255)
                SPC -> spc.ram[p1 and 0xFFFF] = p2.toByte()
                VOL -> spc.volFix = p1 and 0x7F
                REGS -> { xs = p1 and 0xFFFF; ys = p2 and 0xFFFF }
                DBR -> db = p1 and 255
                REC -> { val n = seq.getOrElse(k + 1) { 0 }; k += 3; carregaRecurs(rom, spc, p1, p2, n) }
                REC_V -> carregaRecurs(rom, spc, p1, p2, codi)
                COPIA -> { val n = seq.getOrElse(k + 1) { 0 }; k += 3; for (j in 0 until n) if (p1 + j < rom.d.size) spc.ram[(p2 + j) and 0xFFFF] = rom.d[p1 + j] }
                PUJA, PUJA_V -> { val c = seq.getOrElse(k + 1) { 0 }; val n = if (op == PUJA) seq.getOrElse(k + 2) { 0 } else codi; k += 3
                    if (!pujaPerPorts(rom, spc, p1, p2, n, c)) return false }
                ARRENCA -> { spc.arrenca(p1 and 0xFFFF); spc.executa(buf, 1024); var f = 0; while (f < 24000) { spc.executa(buf, 1000); f += 1000 } }
                NUM -> bus.wr(0x7E0000 or (p1 and 0xFFFF), codi and 255)
                RAM -> { bus.wr(0x7E0000 or (p1 and 0xFFFF), codi and 255); bus.wr(0x7E0000 or ((p1 + 1) and 0xFFFF), (codi shr 8) and 255); bus.wr(0x7E0000 or ((p1 + 2) and 0xFFFF), (codi shr 16) and 255) }
            }
        }
        return true
    }
}
