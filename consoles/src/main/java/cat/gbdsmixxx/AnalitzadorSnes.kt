package cat.gbdsmixxx

/**
 * Analitzador de ROM de SNES (2026-11-24): executa la ROM des del vector de reinici amb la CPU 65816 (`Cpu65816`) i l'SPC700 de l'app (`SnesSpc`, amb la seva ROM d'arrencada),
 * mira què escriu el joc als ports $2140-$2143 i en treu:
 * - la pujada del programa de so (protocol de la ROM d'arrencada de l'SPC700): blocs (adreça de destí, mida i, si són a la ROM sense comprimir, la posició al fitxer) i l'adreça d'execució;
 * - les ordres que el joc envia als ports un cop el motor de so ha arrencat (identificadors de cançó).
 * Només escriu un informe de text i una línia `AUTO_SNES`; el driver automàtic que fa sonar el joc amb aquestes dades encara no existeix.
 * No emula la PPU: els jocs que esperen coses de la pantalla (p. ex. el rellotge del raster) poden no arribar a pujar el so.
 */
class SnesPrincipal(private val rom: RomSnes, private val spc: SnesSpc) : Bus65816 {
    private val wram = ByteArray(0x20000)
    private var wramAdr = 0
    private val regs = IntArray(0x8000)               // $4200-$437F (índex = adreça - $4200)
    private val portW = IntArray(4); private var brut = false
    var nmitimen = 0; var vblank = false; var nmiFlag = false; private var hbl = false
    /**
     * IRQ del temporitzador H/V (2026-12-01, fullsnes «4200h», «4207h-420Ah», «4211h»): l'indicador de $4211 es posa quan el comptador arriba a HTIME/VTIME i es queda posat
     * fins que el joc el llegeix o desactiva la IRQ; mentre és posat, la CPU hi entra (si la I de P ho deixa).
     * El fotograma de l'analitzador són 14000 instruccions: les 3000 primeres, el vblank (línies 225-261), i la resta, les línies 0-224; cada línia, 340 punts.
     */
    var irqFlag = false
    /** S'ha escrit $4200 o un temporitzador ($4207-$420A): cal tornar a calcular `posicionsIrq` (el joc pot canviar de mode a mig fotograma). */
    var irqCanvi = false
    /** Instrucció del fotograma que s'executa ara (la posa el bucle; per als comptadors H/V). */
    var posFot = 0
    /** Línia (V, 0-261) i punt (H, 0-339) d'una instrucció del fotograma, amb el mateix model que `posicionsIrq`. */
    fun hv(n: Int): IntArray {
        val (v, fr) = if (n < 3000) { val x = n * 37.0 / 3000; (225 + x.toInt()) to (x - x.toInt()) } else { val x = (n - 3000) * 225.0 / 11000; x.toInt() to (x - x.toInt()) }
        return intArrayOf(v.coerceIn(0, 261), (fr * 340).toInt().coerceIn(0, 339))
    }
    // Comptadors H/V (fullsnes «2137h», «213Ch/213Dh», «213Fh»): llegir $2137 els desa (si WRIO.7, que val 1 en engegar) i activa el bit 6 de $213F;
    // $213C/$213D donen els 8 bits baixos i, a la segona lectura, el bit 8; llegir $213F esborra el bit 6 i les dues alternances.
    private var opH = 0; private var opV = 0; private var segonH = false; private var segonV = false; private var latch = false; private var wrio = 0xFF
    private fun llegeixPpu(o: Int): Int = when (o) {
        0x2137 -> { if (wrio and 0x80 != 0) { val p = hv(posFot); opH = p[1]; opV = p[0]; latch = true }; 0x21 }
        0x213C -> { val v = if (segonH) (opH shr 8) and 1 else opH and 255; segonH = !segonH; v }
        0x213D -> { val v = if (segonV) (opV shr 8) and 1 else opV and 255; segonV = !segonV; v }
        0x213E -> 0x01
        0x213F -> { val v = (if (latch) 0x40 else 0) or 0x03; latch = false; segonH = false; segonV = false; v }
        else -> 0
    }
    /** Instruccions del fotograma en què es dispara la IRQ, en ordre (buit si està desactivada). */
    fun posicionsIrq(): IntArray {
        val mode = (nmitimen shr 4) and 3; if (mode == 0) return IntArray(0)
        val ht = (regs[7] or (regs[8] shl 8)) and 0x1FF; val vt = (regs[9] or (regs[10] shl 8)) and 0x1FF
        fun pos(v: Int, h: Int): Int { val fr = h.coerceIn(0, 339) / 340.0
            return if (v >= 225) (((v - 225) + fr) * 3000 / 37).toInt().coerceIn(0, 2999) else (3000 + (v + fr) * 11000 / 225).toInt().coerceIn(3000, 13999) }
        return when (mode) {
            1 -> IntArray(262) { l -> pos((l + 225) % 262, ht) }.sortedArray()
            2 -> if (vt < 262) intArrayOf(pos(vt, 0)) else IntArray(0)
            else -> if (vt < 262) intArrayOf(pos(vt, ht)) else IntArray(0)
        }
    }
    var joy = 0
    /** Per a proves: cada escriptura de la CPU als ports (port, valor). */
    @JvmField var alPort: ((Int, Int) -> Unit)? = null
    /** Per a l'analitzador: cada lectura (false) o escriptura (true) dels 8 KB baixos de la WRAM ($0000-$1FFF), amb l'adreça. */
    @JvmField var alWram: ((Int, Boolean, Int) -> Unit)? = null
    var frame = 0
    private var mulA = 0; private var mulR = 0; private var divQ = 0; private var divR = 0
    val xocs = ArrayList<IntArray>()                  // instantànies dels ports (frame, p0, p1, p2, p3) cada cop que la CPU llegeix un port després d'haver-hi escrit

    private fun llegeixPort(i: Int): Int {
        if (brut) { xocs.add(intArrayOf(frame, portW[0], portW[1], portW[2], portW[3])); brut = false }
        return spc.llegeixPort(i)
    }
    override fun rd(a: Int): Int {
        val bk = (a shr 16) and 255; val o = a and 0xFFFF
        if (bk == 0x7E) { if (o < 0x2000) alWram?.invoke(o, false, wram[o].toInt() and 255); return wram[o].toInt() and 255 }
        if (bk == 0x7F) return wram[0x10000 + o].toInt() and 255
        if ((bk and 0x7F) < 0x40) {
            if (o < 0x2000) { alWram?.invoke(o, false, wram[o].toInt() and 255); return wram[o].toInt() and 255 }
            if (o < 0x2100) return 0
            if (o in 0x2137..0x213F) return llegeixPpu(o)
            if (o < 0x2140) return 0
            if (o < 0x2180) return llegeixPort(o and 3)
            if (o == 0x2180) { val v = wram[wramAdr and 0x1FFFF].toInt() and 255; wramAdr++; return v }
            if (o < 0x4000) return 0
            if (o < 0x4200) return 0
            if (o < 0x4380) return when (o) {
                0x4210 -> { val v = (if (nmiFlag) 0x80 else 0) or 2; nmiFlag = false; v }
                0x4211 -> { val v = if (irqFlag) 0x80 else 0; irqFlag = false; v }
                0x4212 -> { hbl = !hbl; (if (vblank) 0x80 else 0) or (if (hbl) 0x40 else 0) }
                0x4214 -> divQ and 255; 0x4215 -> (divQ shr 8) and 255
                0x4216 -> mulR and 255; 0x4217 -> (mulR shr 8) and 255
                0x4218 -> joy and 255; 0x4219 -> (joy shr 8) and 255
                in 0x421A..0x421F -> 0
                else -> regs[o - 0x4200]
            }
        }
        posSram(bk, o).let { if (it >= 0) return sram[it].toInt() and 255 }
        val f = rom.fitxer(bk, o)
        return if (f >= 0) rom.d[f].toInt() and 255 else 0
    }
    /**
     * SRAM del cartutx (2026-12-01; fullsnes «HiROM ---> SRAM at 30h-3Fh,B0h-BFh:6000h-7FFFh», «LoROM ---> SRAM at 70h-7Dh,F0h-FFh:0000h-7FFFh»): els jocs hi desen
     * els ajustos (Tales of Phantasia, el volum) i els tornen a llegir. Comença buida (com un cartutx sense partides) i no es desa enlloc.
     */
    private val sram = ByteArray(0x20000)
    // només si el cartutx en té: els jocs de Capcom (Final Fight 3) comproven que no n'hi hagi (protecció contra còpies) i, si n'hi troben, no arrenquen
    private val midaSram = rom.sramBytes
    private fun posSram(bk: Int, o: Int): Int {
        if (midaSram == 0) return -1
        val b = bk and 0x7F
        return if (rom.hiRom) { if (b in 0x20..0x3F && o in 0x6000..0x7FFF) ((b and 0x0F) shl 13) or (o - 0x6000) else -1 }
        else { if (b in 0x70..0x7D && o < 0x8000) (((b - 0x70) shl 15) or o) and 0x1FFFF else -1 }
    }
    override fun wr(a: Int, v0: Int) {
        val v = v0 and 255; val bk = (a shr 16) and 255; val o = a and 0xFFFF
        posSram(bk, o).let { if (it >= 0) { sram[it] = v.toByte(); return } }
        if (bk == 0x7E) { if (o < 0x2000) alWram?.invoke(o, true, v); wram[o] = v.toByte(); return }
        if (bk == 0x7F) { wram[0x10000 + o] = v.toByte(); return }
        if ((bk and 0x7F) >= 0x40) return
        if (o < 0x2000) { alWram?.invoke(o, true, v); wram[o] = v.toByte(); return }
        if (o in 0x2140..0x217F) { portW[o and 3] = v; brut = true; spc.escriuPort(o and 3, v); alPort?.invoke(o and 3, v); return }
        wrB(o, v)
    }
    /** Escriptura al bus B / registres de la CPU ($2100-$21FF, $4200-$43FF). */
    private fun wrB(o: Int, v: Int) {
        when (o) {
            0x2180 -> { wram[wramAdr and 0x1FFFF] = v.toByte(); wramAdr++ }
            0x2181 -> wramAdr = (wramAdr and 0x1FF00) or v
            0x2182 -> wramAdr = (wramAdr and 0x100FF) or (v shl 8)
            0x2183 -> wramAdr = (wramAdr and 0xFFFF) or ((v and 1) shl 16)
            0x4200 -> { nmitimen = v; irqCanvi = true; if (v and 0x30 == 0) irqFlag = false }          // desactivar la IRQ també la reconeix (fullsnes)
            0x4201 -> { if (wrio and 0x80 != 0 && v and 0x80 == 0) { val p = hv(posFot); opH = p[1]; opV = p[0]; latch = true }; wrio = v }
            0x4202 -> mulA = v
            0x4203 -> mulR = mulA * v
            0x4204 -> regs[0x4204 - 0x4200] = v
            0x4205 -> regs[0x4205 - 0x4200] = v
            0x4206 -> { val n = regs[4] or (regs[5] shl 8); if (v == 0) { divQ = 0xFFFF; divR = n } else { divQ = n / v; divR = n % v }; mulR = divR }
            0x420B -> dma(v)
            in 0x4200..0x437F -> { regs[o - 0x4200] = v; if (o in 0x4207..0x420A) irqCanvi = true }
        }
    }
    private fun lectB(o: Int): Int = if (o == 0x2180) { val v = wram[wramAdr and 0x1FFFF].toInt() and 255; wramAdr++; v } else if (o in 0x2140..0x2143) llegeixPort(o and 3) else 0
    private fun dma(mask: Int) {
        for (c in 0 until 8) {
            if ((mask shr c) and 1 == 0) continue
            val r = 0x100 + c * 16; val ctl = regs[r]; val dest = regs[r + 1]
            var src = regs[r + 2] or (regs[r + 3] shl 8) or (regs[r + 4] shl 16); var n = regs[r + 5] or (regs[r + 6] shl 8); if (n == 0) n = 0x10000
            val pat = when (ctl and 7) { 0 -> intArrayOf(0); 1 -> intArrayOf(0, 1); 2, 6 -> intArrayOf(0, 0); 3, 7 -> intArrayOf(0, 0, 1, 1); 4 -> intArrayOf(0, 1, 2, 3); else -> intArrayOf(0, 1, 0, 1) }
            for (k in 0 until n) {
                val bo = 0x2100 + ((dest + pat[k % pat.size]) and 255)
                if (ctl and 0x80 == 0) wrB(bo, rd(src)) else wr(src, lectB(bo))
                if (ctl and 8 == 0) src = (src and 0xFF0000) or ((src + (if (ctl and 0x10 != 0) -1 else 1)) and 0xFFFF)
            }
        }
    }
}

object AnalitzadorSnes {
    private class Bloc(val adr: Int, val dades: java.io.ByteArrayOutputStream = java.io.ByteArrayOutputStream())

    private fun cercaRom(d: ByteArray, b: ByteArray): Int {
        if (b.size < 16) return -1
        val n = minOf(b.size, 32); val f = b[0]
        var i = 0
        while (i + b.size <= d.size) {
            if (d[i] == f) { var k = 1; while (k < n && d[i + k] == b[k]) k++; if (k == n) { var j = n; while (j < b.size && d[i + j] == b[j]) j++; if (j == b.size) return i } }
            i++
        }
        return -1
    }

    /** Dades de l'anàlisi: blocs pujats a l'SPC700 (adreça i contingut), adreça d'execució (-1 = no arrenca) i ordres posteriors als ports (frame, p0..p3). */
    class Resultat(val blocs: List<Pair<Int, ByteArray>>, val exec: Int, val ordres: List<IntArray>)
    @Volatile var ultim: Resultat? = null

    private fun spcAmbBlocs(blocs: List<Pair<Int, ByteArray>>, exec: Int): SnesSpc {
        val s = SnesSpc(); for ((adr, d) in blocs) for (k in d.indices) s.ram[(adr + k) and 0xFFFF] = d[k]
        s.arrenca(exec); return s
    }
    private fun energia(s: SnesSpc, n: Int): Long {
        val buf = ShortArray(2048); var e = 0L; var fet = 0
        while (fet < n) { val q = minOf(1024, n - fet); s.executa(buf, q); for (i in 0 until 2 * q) e += Math.abs(buf[i].toInt()); fet += q }
        return e
    }
    /** Fotograma fins al qual l'analitzador prem Start (i A); després només A. */
    const val START_FINS = 1900
        /** Mostres d'àudio (32040 Hz) amb què s'espera que el motor hagi arrencat; passa dels 20000 que fa servir `SnesSpc` per als ports pendents. */
    private const val ARRENCA = 24000
    /** Temps (mostres) que es deixa al motor després dels codis d'inici, abans de demanar-li cap cançó. */
    const val ESPERA = 16000
    /**
     * Sondeig en fred: amb els blocs pujats i el motor arrencat, es posa cada codi (1-255) al port 0 d'un SPC700 nou i es mira si sona (energia alta a les dues meitats del primer segon) i si continua sonant al cap de 5 s (cançó; els efectes s'acaben abans).
     * Torna els codis que fan sonar alguna cosa; res si el motor ja sona sol abans de posar-hi res. `progres` rep el codi que s'està provant.
     */
    fun proba(blocs: List<Pair<Int, ByteArray>>, exec: Int, llindar: Long = 100000L, progres: ((Int) -> Unit)? = null): List<Int> {
        val b = spcAmbBlocs(blocs, exec); energia(b, ARRENCA)
        if (energia(b, 16000) > llindar) return emptyList()
        val trobats = ArrayList<Int>(); val vistos = HashSet<List<Long>>()
        for (v in 1..255) {
            progres?.invoke(v)
            val s = spcAmbBlocs(blocs, exec); energia(s, ARRENCA)
            s.escriuPort(0, v)
            val e1 = energia(s, 16000); val e2 = energia(s, 16000)
            if (e1 <= llindar || e2 <= llindar) continue
            // cançó o efecte: una cançó continua sonant al cap de 5 s (els efectes, no); es mira el segon 5-6
            val e3 = energia(s, 4 * 32040); val e4 = energia(s, 32040)
            // el mateix so exacte que un codi anterior (dos codis per a la mateixa cançó): no es repeteix
            if (e4 > 2 * llindar && vistos.add(listOf(e1, e2, e3, e4))) trobats.add(v)
        }
        return trobats.filter { it and 0x80 == 0 || (it and 0x7F) !in trobats }          // el bit 7 sol ser un mirall del mateix codi
    }

    /** Executa la rutina de so del joc (`adr`, 24 bits) amb A = `a`, amb l'SPC700 intercalat, fins que torna (RTL). Fals si no torna en `max` instruccions. */
    fun cridaRutina(c: Cpu65816, s: SnesSpc, adr: Int, a: Int, max: Int = 6_000_000): Boolean {
        c.crida(adr, a); var acc = 0.0; var n = 0
        while (!c.tornat && n < max) { c.pas(); n++; acc += 0.4; while (acc >= 1.0) { s.provaPas(); acc -= 1.0 } }
        return c.tornat
    }
    /**
     * Sondeig amb la rutina de so del joc: amb els blocs de la ROM d'arrencada pujats i el programa arrencat, es crida la rutina amb els codis d'inici que hi passa el joc
     * (`ini`; p. ex. el que puja el motor) i després amb cada codi 1-255; la rutina fa la pujada que calgui (cançons que no són al motor) i el demana. Es queden els codis que
     * continuen sonant al cap de 5 s.
     */
    fun probaCrida(rom: RomSnes, blocs: List<Pair<Int, ByteArray>>, exec: Int, rutina: Int, ini: IntArray, llindar: Long = 100000L): List<Int> {
        fun prepara(): Pair<SnesSpc, Cpu65816>? {
            val s = spcAmbBlocs(blocs, exec); energia(s, ARRENCA)
            val c = Cpu65816(SnesPrincipal(rom, s))
            for (x in ini) if (!cridaRutina(c, s, rutina, x)) return null
            energia(s, ESPERA)          // el motor ha d'indicar que és lliure abans que la rutina hi pugi res (el joc deixa passar fotogrames)
            return s to c
        }
        val (b, _) = prepara() ?: return emptyList()
        if (energia(b, 16000) > llindar) return emptyList()
        val trobats = ArrayList<Int>(); val vistos = HashSet<List<Long>>()
        for (v in 1..255) {
            val (s, c) = prepara() ?: continue
            if (!cridaRutina(c, s, rutina, v)) continue
            val e1 = energia(s, 16000); val e2 = energia(s, 16000)
            if (e1 <= llindar || e2 <= llindar) continue
            val e3 = energia(s, 4 * 32040); val e4 = energia(s, 32040)
            // el mateix so exacte que un codi anterior (dos codis per a la mateixa cançó): no es repeteix
            if (e4 > 2 * llindar && vistos.add(listOf(e1, e2, e3, e4))) trobats.add(v)
        }
        return trobats.filter { it and 0x80 == 0 || (it and 0x7F) !in trobats }
    }

    /**
     * Sondeig sense blocs (2026-12-01, com els drivers de Final Fight 3, Illusion of Time i Joe & Mac): la seqüència `seq` (`SeqSnes`; el codi va a la crida marcada amb `v`)
     * amb cada valor, igual que farà el driver. Es queden els codis que continuen sonant al cap de 5 s. `rapid`: només si sona alguna cosa diferent al primer segon.
     */
    fun probaSeq(rom: RomSnes, seq: String, valors: IntRange, llindar: Long = 100000L, rapid: Boolean = false): List<Int> {
        val sq = try { SeqSnes.llegeix(seq) } catch (e: Throwable) { return emptyList() }
        val buit = seq.substringBeforeLast(";c")          // sense la crida de la cançó: ha d'estar en silenci
        run { val s = SnesSpc(); if (!SeqSnes.executa(SeqSnes.llegeix(buit), s, rom, 0)) return emptyList(); if (energia(s, 16000) > llindar) return emptyList() }
        val trobats = ArrayList<Int>(); val vistos = HashSet<List<Long>>()
        for (v in valors) {
            val s = SnesSpc(); if (!SeqSnes.executa(sq, s, rom, v)) continue
            val e1 = energia(s, 16000); val e2 = energia(s, 16000)
            if (e1 <= llindar || e2 <= llindar) continue
            if (rapid) { if (vistos.add(listOf(e1, e2))) trobats.add(v); continue }
            val e3 = energia(s, 4 * 32040); val e4 = energia(s, 32040)
            if (e4 > 2 * llindar && vistos.add(listOf(e1, e2, e3, e4))) trobats.add(v)
        }
        return trobats.filter { it and 0x80 == 0 || (it and 0x7F) !in trobats }
    }

    /** Una crida gravada: SP després del JSL, adreça, A, X, Y, mida dels registres (1 = A de 16 bits, 2 = X/Y de 16 bits), fotograma; entrades = WRAM llegida abans d'escriure-la. */
    class GravCrida(val sp: Int, val adr: Int, val a: Int, val x: Int, val y: Int, val mida: Int, val frame: Int, val curta: Boolean = false, val dbr: Int = 0) {
        val entrades = LinkedHashMap<Int, Int>(); val escrits = HashSet<Int>(); var so = false; var vist = false
        fun clau() = listOf(adr, a, x, y, mida, dbr) + entrades.entries.map { (it.key shl 8) or it.value }
    }

    /**
     * Sondeig per gravació (2026-12-01; el mètode de Final Fight 3, Illusion of Time, Joe & Mac, Mystic Quest i Tales of Phantasia, fet sol): les crides de so del joc fins a la
     * primera nota es tornen a fer sense el joc (seqüència `SeqSnes`: els paràmetres de WRAM amb `m`, X/Y amb `x`, A fix), amb l'espera entre fotogrames. Si sona en silenci de
     * volum, es prova el volum fix (`v20`). Després es busca el paràmetre que canvia la cançó: l'A o un byte d'entrada de les últimes crides (prova curta 1-24) i l'escombrat sencer.
     * Torna (seqüència, codis) o null.
     */
    private fun fl(m: Int) = (if (m and 1 != 0) "a" else "") + (if (m and 2 != 0) "x" else "")
    /** Seqüència de les crides `l` (`idx`: la que porta el codi; `param`: -1 = A, si no l'adreça de WRAM), amb volum fix si `vol`. */
    private fun muntaSeq(l: List<GravCrida>, vol: Boolean, idx: Int, param: Int): String {
        val b = StringBuilder(if (vol) "v20;i" else "i")
        for ((i, k) in l.withIndex()) {
            if (i > 0) b.append(";w").append(((k.frame - l[i - 1].frame) * 534).coerceIn(534, 16020))
            for ((o, v) in k.entrades) b.append(if (i == idx && o == param) ";n%X".format(o) else ";m%X=%X".format(o, v))
            if (k.x != 0 || k.y != 0) b.append(";x%X:%X".format(k.x, k.y))
            if (k.dbr != 0) b.append(";D%X".format(k.dbr))
            val a = if (k.mida and 1 != 0) k.a else k.a and 255
            b.append(";c%X/%s%s".format(k.adr, fl(k.mida), if (k.curta) "j" else "")).append(if (i == idx && param == -1) "v" else "=%X".format(a))
        }
        return b.toString()
    }
    /**
     * Sondeig per rutina candidata (2026-12-01, el driver de Super Street Fighter II fet sol): per a cada rutina cridada amb A diferents (`candidates`, en ordre), es fan
     * sense el joc les crides de so anteriors a la seva primera crida i la candidata amb A = codi (amb el seu DBR i les entrades de WRAM). Es queda la que dona més sons.
     */
    fun probaCandidates(rom: RomSnes, crides: List<GravCrida>, candidates: List<Int>, totes: List<GravCrida>, sb: StringBuilder): Pair<String, List<Int>>? {
        var millor = 0; var triat: String? = null
        for (r in candidates.take(8)) {
            val primera = totes.first { it.adr == r }
            val abans = crides.filter { it.frame < primera.frame }
            val unes = ArrayList<GravCrida>(); for (k in abans) if (unes.isEmpty() || unes.last().clau() != k.clau()) unes.add(k)
            val pre = if (unes.size <= 48) unes else unes.take(24) + unes.takeLast(24)
            val l = pre + primera
            for (vol in listOf(false, true)) {
                val sq = muntaSeq(l, vol, l.size - 1, -1); val n = probaSeq(rom, sq, 1..40, rapid = true).size
                sb.append("  candidata \$%06X%s: %d sons diferents (A = 1-40)\n".format(r, if (vol) " amb volum fix" else "", n))
                if (n > millor) { millor = n; triat = sq }
                if (n > 0) break
            }
        }
        val t = triat ?: return null
        if (millor < 2) return null
        val c = probaSeq(rom, t, 0..255)
        return if (c.isEmpty()) null else t to c
    }

    fun probaGravacio(rom: RomSnes, crides: List<GravCrida>, kon1: Int, sb: StringBuilder): Pair<String, List<Int>>? {
        val fins = crides.filter { it.frame <= kon1 }
        if (fins.isEmpty()) return null
        val unes = ArrayList<GravCrida>(); for (k in fins) if (unes.isEmpty() || unes.last().clau() != k.clau()) unes.add(k)
        val l = if (unes.size <= 64) unes else unes.take(32) + unes.takeLast(32)
        fun fl(m: Int) = (if (m and 1 != 0) "a" else "") + (if (m and 2 != 0) "x" else "")
        /** `var`: (índex de la crida, -1 = A o adreça de WRAM) del paràmetre que porta el codi. */
        fun munta(vol: Boolean, idx: Int, param: Int): String {
            val b = StringBuilder(if (vol) "v20;i" else "i")
            for ((i, k) in l.withIndex()) {
                if (i > 0) b.append(";w").append(((k.frame - l[i - 1].frame) * 534).coerceIn(534, 16020))
                for ((o, v) in k.entrades) b.append(if (i == idx && o == param) ";n%X".format(o) else ";m%X=%X".format(o, v))
                if (k.x != 0 || k.y != 0) b.append(";x%X:%X".format(k.x, k.y))
                if (k.dbr != 0) b.append(";D%X".format(k.dbr))
                val a = if (k.mida and 1 != 0) k.a else k.a and 255
                b.append(";c%X/%s%s".format(k.adr, fl(k.mida), if (k.curta) "j" else "")).append(if (i == idx && param == -1) "v" else "=%X".format(a))
            }
            return b.toString()
        }
        // la seqüència tal com la fa el joc ha de sonar
        fun sona(sq: String): Boolean { val s = SnesSpc(); if (!SeqSnes.executa(SeqSnes.llegeix(sq), s, rom, 0)) return false; energia(s, 8000); return energia(s, 32040) > 100000L }
        var vol = false
        if (!sona(munta(false, -1, 0))) { if (sona(munta(true, -1, 0))) vol = true else { sb.append("Sondeig per gravació: ${l.size} crides de so fins a la primera nota (fotograma $kon1); sense el joc no sona\n"); return null } }
        sb.append("Sondeig per gravació: ${l.size} crides de so fins a la primera nota (fotograma $kon1)${if (vol) ", amb volum fix" else ""}\n")
        var millor = 0; var triat: String? = null
        for (i in (l.size - 3).coerceAtLeast(0) until l.size) {
            val params = listOf(-1) + l[i].entrades.keys.take(12)
            for (pm in params) {
                val sq = munta(vol, i, pm); val n = probaSeq(rom, sq, 1..24, rapid = true).size
                if (n > 1) sb.append("  crida \$%06X, %s: %d\n".format(l[i].adr, if (pm < 0) "A" else "WRAM \$%04X".format(pm), n))
                if (n > millor) { millor = n; triat = sq }
            }
        }
        val t = triat ?: return null
        if (millor < 2) return null
        val c = probaSeq(rom, t, 0..255)
        return if (c.isEmpty()) null else t to c
    }

    fun analitza(nom: String, bytes: ByteArray, frames: Int = 2400, proba: Boolean = true): String {
        val sb = StringBuilder("== $nom ==\n")
        val rom = RomSnes(bytes)
        val crc = java.util.zip.CRC32().also { it.update(bytes) }.value
        sb.append("Mida %d bytes, CRC32 %08X, %s, títol «%s»\n".format(bytes.size, crc, if (rom.hiRom) "HiROM" else "LoROM", rom.titol))
        val refs = RegistreDrivers.driversDeRom(SistemaDriver.SNES, bytes)
        if (refs.isNotEmpty()) sb.append("Driver existent: ").append(refs.joinToString { it.nom }).append('\n')
        val spc = SnesSpc(); val bus = SnesPrincipal(rom, spc); val cpu = Cpu65816(bus)
        var fase = 0; var vistIpl = false; var entrada = -1; val escrit = BooleanArray(0x10000); val escr = ArrayList<Int>()
        val out = ShortArray(64)
        // Rutina de so: la que és a dalt de la pila de JSL quan la CPU escriu per primer cop al port 0 un cop arrencat el programa pujat; i els codis (A) amb què el joc la crida
        val pilaJsl = ArrayDeque<Int>(); val codisPer = HashMap<Int, ArrayList<Int>>(); var rutina = -1
        cpu.alJsl = { t, a -> pilaJsl.addLast(t); val l = codisPer.getOrPut(t) { ArrayList() }; if (l.size < 64) l.add(a and 255) }
        cpu.alRtl = { pilaJsl.removeLastOrNull() }
        // Rutines de so (2026-12-01): a cada escriptura als ports, la crida JSL més interna activa (per la pila: les de SP més baix que l'actual ja han tornat); en ordre,
        // cada rutina amb l'A (byte baix) de la primera crida. Per al sondeig sense blocs.
        // (A sencer i mida dels registres: «a» = A de 16 bits, «x» = X/Y de 16 bits, com a `SeqSnes`)
        val actives = ArrayList<IntArray>(); val rutinesSo = LinkedHashMap<Int, IntArray>()
        val jslAbans = cpu.alJsl
        cpu.alJsl = { t, av -> jslAbans?.invoke(t, av); val sp = cpu.sp; actives.removeAll { it[0] <= sp }; actives.add(intArrayOf(sp, t, cpu.a and 0xFFFF, (if (cpu.fm) 0 else 1) or (if (cpu.fx) 0 else 2))) }
        // Gravació (2026-12-01, com l'analitzador de GB): cada crida JSL amb els seus registres d'entrada i els bytes de la WRAM baixa que llegeix abans d'haver-los escrit
        // (els paràmetres que el joc li deixa); les que escriuen als ports, en ordre, són les crides de so. I el primer KON del DSP (la primera nota).
        val fr = ArrayList<GravCrida>(); val cridesSo = ArrayList<GravCrida>(); val totesSo = ArrayList<GravCrida>(); var kon1 = -1
        val jsl2 = cpu.alJsl
        cpu.alJsl = { t, av -> jsl2?.invoke(t, av); val sp = cpu.sp; fr.removeAll { it.sp <= sp }
            fr.add(GravCrida(sp, t, cpu.a and 0xFFFF, cpu.x, cpu.y, (if (cpu.fm) 0 else 1) or (if (cpu.fx) 0 else 2), bus.frame, false, cpu.dbr)) }
        // també les subrutines de JSR (Super Street Fighter II: «toca la cançó A» és C0:0B55, una JSR amb el banc de dades $87)
        cpu.alJsr = { t -> val sp = cpu.sp; fr.removeAll { it.sp <= sp }
            fr.add(GravCrida(sp, t, cpu.a and 0xFFFF, cpu.x, cpu.y, (if (cpu.fm) 0 else 1) or (if (cpu.fx) 0 else 2), bus.frame, true, cpu.dbr)) }
        bus.alWram = { o, w, v -> if (fr.isNotEmpty()) { val sp = cpu.sp; for (k in fr) { if (k.sp < sp) continue
            if (w) k.escrits.add(o) else if (o !in k.escrits && o !in k.entrades && k.entrades.size < 48 && o < ((sp and 0xFFFF) - 0x40).coerceAtLeast(0x100)) k.entrades[o] = v } } }
        spc.alDsp = { r, v -> if (r == 0x4C && v != 0 && kon1 < 0 && fase >= 1) kon1 = bus.frame }
        bus.alPort = { p, _ ->
            if (rutina < 0 && fase >= 1 && p == 0 && pilaJsl.isNotEmpty()) rutina = pilaJsl.last()
            val sp = cpu.sp; actives.removeAll { it[0] < sp }
            actives.minByOrNull { it[0] }?.let { k -> if (rutinesSo.size < 12 && k[1] !in rutinesSo) rutinesSo[k[1]] = intArrayOf(k[2], k[3]) }
            fr.removeAll { it.sp < sp }
            fr.minByOrNull { it.sp }?.let { k -> if (!k.so && cridesSo.size < 600) { k.so = true; cridesSo.add(k) } }
            for (k in fr) if (!k.vist && totesSo.size < 4000) { k.vist = true; totesSo.add(k) }
        }
        try {
            cpu.reset()
            var acc = 0.0
            // Carregadors propis (SMT2): quan el programa pujat per la ROM d'arrencada rep més dades pels ports i les escriu a la RAM, es registren les escriptures
            // (fase 1) fins que l'SPC700 salta a executar alguna cosa que hi ha escrit (l'entrada del motor de debò; fase 2).
            spc.alEscriure = { ad, v -> if (fase == 1) { escrit[ad] = true; escr.add((ad shl 8) or (v and 255)) } }
            for (f in 0 until frames) {
                bus.frame = f; bus.vblank = true; bus.nmiFlag = true
                // el joc surt de la pantalla de títol amb Start/A a intervals
                // Start només fins a l'arrencada dels menús (2026-12-01): en combat, Start fa la pausa i la música s'atura (Super Street Fighter II); després, només A
                bus.joy = if (f % 240 in 120..128) (if (f < START_FINS) 0x1080 else 0x0080) else 0
                if (bus.nmitimen and 0x80 != 0) cpu.nmi()
                // CPU i SPC700 intercalats instrucció a instrucció (unes 0,4 de l'SPC700 per cada una de la CPU, la proporció de velocitats de la consola): hi ha jocs que
                // esperen una resposta que l'SPC700 només deixa als ports uns quants cicles (el SMT2: el ressò de l'ordre d'execució de la ROM d'arrencada, que el seu
                // carregador esborra just en començar). Amb l'SPC700 a blocs de mostres la resposta desapareix abans que la CPU la llegeixi.
                var n = 0; var irqs = bus.posicionsIrq(); var ki = 0
                while (n < 14000) {
                    if (n >= 3000) bus.vblank = false
                    if (bus.irqCanvi) { bus.irqCanvi = false; irqs = bus.posicionsIrq(); ki = 0; while (ki < irqs.size && irqs[ki] < n) ki++ }
                    while (ki < irqs.size && irqs[ki] <= n) { bus.irqFlag = true; ki++ }
                    if (bus.irqFlag) cpu.irq()
                    bus.posFot = n
                    cpu.pas(); n++
                    acc += 0.4
                    while (acc >= 1.0) {
                        spc.provaPas(); acc -= 1.0
                        if (fase < 2) { val p = spc.pcAra; if (p >= 0xFFC0) vistIpl = true else if (fase == 0 && vistIpl) fase = 1 else if (fase == 1 && escrit[p]) { entrada = p; fase = 2; spc.alEscriure = null } }
                    }
                }
            }
        } catch (e: Throwable) { sb.append("La CPU s'ha aturat al frame %d (PC %02X:%04X): %s\n".format(bus.frame, cpu.pbr, cpu.pc, e.message ?: e.javaClass.simpleName)) }
        sb.append("Estat final de la CPU: PC %02X:%04X, ports de l'SPC700 %02X %02X %02X %02X, NMI %s\n".format(cpu.pbr, cpu.pc, spc.llegeixPort(0), spc.llegeixPort(1), spc.llegeixPort(2), spc.llegeixPort(3), if (bus.nmitimen and 0x80 != 0) "activada" else "desactivada"))
        // pujada del programa de so (protocol de la ROM d'arrencada de l'SPC700)
        val blocs = ArrayList<Bloc>(); var cur: Bloc? = null; var cnt = 0; var exec = -1; var inici = 0; var comencat = false
        for ((ix, s) in bus.xocs.withIndex()) {
            val p0 = s[1]; val p1 = s[2]; val adr = s[3] or (s[4] shl 8)
            if (cur != null && p0 == cnt) { cur.dades.write(p1); cnt = (cnt + 1) and 255; continue }
            if (!comencat && p0 != 0xCC) continue                          // abans de la primera ordre d'inici (0xCC) no és la pujada
            if (p1 != 0) { cur = Bloc(adr); blocs.add(cur); cnt = 0; comencat = true } else { exec = adr; inici = ix + 1; break }
        }
        ultim = Resultat(blocs.map { it.adr to it.dades.toByteArray() }, exec, if (exec >= 0) bus.xocs.subList(inici, bus.xocs.size).toList() else emptyList())
        spc.alEscriure = null
        // Trams contigus escrits pel carregador propi (de 16 bytes o més); el contingut és el de la RAM al final de la fase 1 (l'últim valor escrit a cada adreça)
        val propis = ArrayList<Pair<Int, ByteArray>>()
        if (entrada >= 0) {
            val fet = BooleanArray(0x10000); val ram = IntArray(0x10000) { -1 }
            for (x in escr) ram[x shr 8] = x and 255
            var a = 0
            while (a < 0x10000) {
                if (ram[a] < 0 || fet[a]) { a++; continue }
                var b = a; while (b < 0x10000 && ram[b] >= 0) { fet[b] = true; b++ }
                if (b - a >= 16) propis.add(a to ByteArray(b - a) { ram[a + it].toByte() })
                a = b
            }
        }
        sb.append("Pujada de so: ${blocs.size} blocs").append(if (exec >= 0) ", execució a SPC \$%04X\n".format(exec) else " (sense execució: el joc no ha arribat a arrencar el motor)\n")
        for (b in blocs) {
            val d = b.dades.toByteArray(); val pos = cercaRom(rom.d, d)
            sb.append("  SPC \$%04X, %d bytes, %s\n".format(b.adr, d.size, if (pos >= 0) "a la ROM, posició \$%X".format(pos) else "NO és a la ROM tal qual (comprimit o muntat per codi)"))
        }
        // Blocs del driver: els de la ROM d'arrencada o, si el programa pujat és un carregador propi, el que aquest ha escrit i on ha saltat
        var blocsDrv: List<Pair<Int, ByteArray>> = blocs.map { it.adr to it.dades.toByteArray() }
        var execDrv = exec
        if (entrada >= 0) {
            val tot = propis.sumOf { it.second.size }
            sb.append("Carregador propi: ha escrit ${propis.size} trams (%d bytes) i ha saltat a SPC \$%04X\n".format(tot, entrada))
            for ((ad, d) in propis) { val pos = cercaRom(rom.d, d); sb.append("  SPC \$%04X, %d bytes, %s\n".format(ad, d.size, if (pos >= 0) "a la ROM, posició \$%X".format(pos) else "NO és a la ROM tal qual")) }
            blocsDrv = propis; execDrv = entrada
        }
        val posicions = blocsDrv.map { cercaRom(rom.d, it.second) }
        val totsRom = blocsDrv.isNotEmpty() && posicions.all { it >= 0 }
        // Primer, amb la rutina de so del joc (també treu les cançons que es pugen abans de sonar); si no en surt res, posant codis directament al port 0
        val blocsIpl = blocs.map { it.adr to it.dades.toByteArray() }
        val posIpl = blocsIpl.map { cercaRom(rom.d, it.second) }
        val ini = if (rutina >= 0) intArrayOf(codisPer[rutina]?.firstOrNull() ?: 0) else IntArray(0)
        var codis: List<Int> = emptyList(); var perRutina = false
        if (rutina >= 0) sb.append("Rutina de so del joc: JSL \$%02X:%04X (codis d'inici: %s)\n".format(rutina shr 16, rutina and 0xFFFF, ini.joinToString(" ") { "%02X".format(it) }))
        if (proba && rutina >= 0 && exec >= 0 && blocsIpl.isNotEmpty() && posIpl.all { it >= 0 }) {
            codis = probaCrida(rom, blocsIpl, exec, rutina, ini); perRutina = codis.isNotEmpty()
        }
        if (codis.isEmpty() && execDrv >= 0 && proba && totsRom) codis = proba(blocsDrv, execDrv)
        // Sense blocs: rutina d'inici (cap, o una de les anteriors a la de cançó) i rutina de cançó, cridades amb la mida de registres del joc (seqüència); una prova curta
        // (1-24) per parella i la sencera amb la millor
        var seqTrobada: String? = null
        if (codis.isEmpty() && proba && rutinesSo.isNotEmpty()) {
            fun fl(f: Int) = (if (f and 1 != 0) "a" else "") + (if (f and 2 != 0) "x" else "")
            val rs = rutinesSo.keys.toList(); var millor = 0; val sbp = StringBuilder()
            for ((j, r) in rs.withIndex()) for (i in -1 until j) {
                val ini = if (i < 0) "" else rs[i].let { k -> val v = rutinesSo[k]!!; "c%X/%s=%X;w16020;".format(k, fl(v[1]), if (v[1] and 1 != 0) v[0] else v[0] and 255) }
                val sq = "i;" + ini + "c%X/%sv".format(r, fl(rutinesSo[r]!![1]))
                val n = probaSeq(rom, sq, 1..24, rapid = true).size
                if (n > 0) sbp.append("  %s: %d\n".format(sq, n))
                if (n > millor) { millor = n; seqTrobada = sq }
            }
            if (sbp.isNotEmpty()) sb.append("Sondeig sense blocs (seqüència: sons diferents amb el codi 1-24):\n").append(sbp)
            seqTrobada?.let { codis = probaSeq(rom, it, 0..255) }
            if (codis.isEmpty()) seqTrobada = null
        }
        // Candidates a «toca la cançó A» (2026-12-01; Super Street Fighter II: C0:0B55, una JSR amb DBR $87, A = 22, 23, 24, 17): rutines de la cadena que escriu als ports
        // cridades amb valors d'A diferents. El driver es fa cridant-les sense el joc (seqüència `c<adr>/jv` amb `D<banc>`), després de pujar el motor.
        run {
            val per = totesSo.groupBy { it.adr }.filter { (_, l) -> l.map { it.a and 255 }.distinct().size >= 2 }
            if (per.isNotEmpty()) {
                sb.append("Rutines de so cridades amb A diferents (candidates a «toca la cançó A»):\n")
                for ((adr, l) in per.entries.sortedBy { it.value.first().frame }.take(12))
                    sb.append("  \$%06X%s DBR \$%02X: %s\n".format(adr, if (l[0].curta) " (JSR)" else "", l[0].dbr, l.take(16).joinToString(" ") { "f%d A=%02X".format(it.frame, it.a and 255) }))
            }
        }
        if (codis.isEmpty() && proba && kon1 >= 0 && cridesSo.isNotEmpty()) {
            val r = probaGravacio(rom, cridesSo, kon1, sb)
            if (r != null) { seqTrobada = r.first; codis = r.second }
        }
        if (codis.isEmpty() && proba && cridesSo.isNotEmpty()) {
            val cand = totesSo.groupBy { it.adr }.filter { (_, l) -> l.map { it.a and 255 }.distinct().size >= 2 }.entries.sortedBy { it.value.first().frame }.map { it.key }
            if (cand.isNotEmpty()) { sb.append("Sondeig per rutina candidata:\n"); val r = probaCandidates(rom, cridesSo, cand, totesSo, sb); if (r != null) { seqTrobada = r.first; codis = r.second } }
        }
        if (exec >= 0) {
            val ords = bus.xocs.subList(inici, bus.xocs.size)
            sb.append("Ordres als ports després d'arrencar el motor: ${ords.size}. Les primeres:\n")
            for (s in ords.take(40)) sb.append("  frame %4d: %02X %02X %02X %02X\n".format(s[0], s[1], s[2], s[3], s[4]))
            if (!totsRom) sb.append("No es pot fer driver: alguna part del programa de so no és a la ROM tal qual\n")
            sb.append("Cançons (codis al port 0 que continuen sonant al cap de 5 s; sondeig en fred): %d%s\n".format(codis.size, if (codis.isEmpty()) "" else " (" + codis.take(40).joinToString(" ") { "%02X".format(it) } + (if (codis.size > 40) " …" else "") + ")"))
            if (seqTrobada != null) sb.append("AUTO_SNES crc=%08X blocs=- exec=0 port=0 seq=%s codis=%s\n".format(crc, seqTrobada, codis.joinToString(",") { "%X".format(it) }))
            else if (codis.isNotEmpty() && perRutina) sb.append("AUTO_SNES crc=%08X blocs=%s exec=%X port=0 crida=%X ini=%s codis=%s\n".format(crc, blocsIpl.indices.joinToString(";") { "%X:%X:%X".format(posIpl[it], blocsIpl[it].first, blocsIpl[it].second.size) }, exec, rutina, ini.joinToString(",") { "%X".format(it) }, codis.joinToString(",") { "%X".format(it) }))
            else if (codis.isNotEmpty()) sb.append("AUTO_SNES crc=%08X blocs=%s exec=%X port=0 codis=%s\n".format(crc, blocsDrv.indices.joinToString(";") { "%X:%X:%X".format(posicions[it], blocsDrv[it].first, blocsDrv[it].second.size) }, execDrv, codis.joinToString(",") { "%X".format(it) }))
        }
        return sb.toString()
    }
}
