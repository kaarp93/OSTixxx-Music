package cat.gbdsmixxx

/**
 * Seqüència de passos d'un driver de SNES (2026-12-01, `seq=` d'`AUTO_SNES`): per als motors que no es fan sonar amb un sol codi, p. ex. Illusion of Time (Quintet):
 * puja el motor amb una rutina del joc, el posa en mode de càrrega pel port 0, posa l'adreça de la cançó (a la ROM) a la RAM, la puja amb una altra rutina i la fa sonar.
 * Tot ho fa el codi del joc sobre les dades de la ROM; el driver només en diu l'ordre. Es desa com a triplets (op, p1, p2):
 *  - `i` (IPL, 0): l'SPC700 nou arriba a la seva ROM d'arrencada;
 *  - `c<adr>[/axv][=<A>]` (CRIDA, 1): JSL a la rutina; `a` = A de 16 bits, `x` = X/Y de 16 bits, `v` = A = codi de la cançó, `h` = A = segon byte del codi (codi = grup × 256 + cançó), `=<A>` = A fix (hex);
 *  - `p<port><valor>` (PORT, 2): un valor (2 xifres hex) a un port (1 xifra);
 *  - `w<mostres>` (ESPERA, 3): l'SPC700 sol, en decimal;
 *  - `r<adr>` (RAM, 4): el codi de la cançó (24 bits, little endian) a la WRAM del banc $7E;
 *  - `m<adr>=<valor>` (BYTE, 5): un byte fix (hex) a la WRAM del banc $7E (paràmetres que el joc hi deixa, p. ex. Mystic Quest a $0600-$0603);
 *  - `x<X>:<Y>` (REGS, 9): X i Y (hex) de la crida següent;
 *  - `n<adr>` (NUM, 8): el byte baix del codi a la WRAM del banc $7E (el joc hi deixa el número de cançó);
 *  - `v<valor>` (VOL, 7): volum fix (hex, 1-7F) de totes les veus al DSP (el motor el calcula d'un estat del joc que el driver no té; Tales of Phantasia);
 *  - `s<adr>=<valor>` (SPC, 6): un byte fix (hex) a la RAM de l'SPC700 (estat del motor que el joc hi deixa, p. ex. el volum, fix per a cada joc).
 */
object SeqSnes {
    const val IPL = 0; const val CRIDA = 1; const val PORT = 2; const val ESPERA = 3; const val RAM = 4; const val BYTE = 5; const val SPC = 6; const val VOL = 7; const val NUM = 8; const val REGS = 9

    /** Text (`i;c82908E/x;w8000;p0F0`) -> triplets. Llença si no s'entén. */
    fun llegeix(t: String): IntArray {
        val o = ArrayList<Int>()
        for (p in t.split(";").map { it.trim() }.filter { it.isNotEmpty() }) {
            when (p[0]) {
                'i' -> o.addAll(listOf(IPL, 0, 0))
                'c' -> { val q = p.substring(1).substringBefore('='); val adr = q.substringBefore('/').toInt(16); val f = q.substringAfter('/', "")
                    val fix = p.substringAfter('=', "").takeIf { it.isNotEmpty() }?.toInt(16)
                    o.addAll(listOf(CRIDA, adr, (if ('a' in f) 1 else 0) or (if ('x' in f) 2 else 0) or (if ('v' in f) 4 else 0) or (if ('h' in f) 16 else 0) or (if (fix != null) 8 or ((fix and 0xFFFF) shl 8) else 0))) }
                'p' -> o.addAll(listOf(PORT, p.substring(1, 2).toInt(16), p.substring(2).toInt(16)))
                'w' -> o.addAll(listOf(ESPERA, p.substring(1).toInt(), 0))
                'r' -> o.addAll(listOf(RAM, p.substring(1).toInt(16), 0))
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

    /** Executa la seqüència sobre un SPC700 nou. Fals si una crida no torna. */
    fun executa(seq: IntArray, spc: SnesSpc, rom: RomSnes, codi: Int): Boolean {
        val bus = SnesPrincipal(rom, spc); val cpu = Cpu65816(bus); val buf = ShortArray(2048)
        alBus?.invoke(bus)
        var k = 0; var xs = 0; var ys = 0
        while (k + 2 < seq.size) {
            val op = seq[k]; val p1 = seq[k + 1]; val p2 = seq[k + 2]; k += 3
            when (op) {
                IPL -> repeat(100_000) { spc.provaPas() }
                CRIDA -> {
                    val av = if (p2 and 4 != 0) codi else if (p2 and 16 != 0) (codi shr 8) and 255 else if (p2 and 8 != 0) (p2 shr 8) and 0xFFFF else 0
                    cpu.crida(p1, av); cpu.a = av and (if (p2 and 1 != 0) 0xFFFF else 0xFF); cpu.x = xs; cpu.y = ys; xs = 0; ys = 0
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
                NUM -> bus.wr(0x7E0000 or (p1 and 0xFFFF), codi and 255)
                RAM -> { bus.wr(0x7E0000 or (p1 and 0xFFFF), codi and 255); bus.wr(0x7E0000 or ((p1 + 1) and 0xFFFF), (codi shr 8) and 255); bus.wr(0x7E0000 or ((p1 + 2) and 0xFFFF), (codi shr 16) and 255) }
            }
        }
        return true
    }
}
