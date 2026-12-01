package cat.gbdsmixxx

/**
 * Driver de SNES guiat per dades (`AUTO_SNES`, de l'analitzador de SNES): puja a l'SPC700 els blocs de so que el joc hi puja (copiats de la ROM: `blocs` són triplets posició a la ROM,
 * adreça de destí i mida), hi arrenca a `exec` i escriu al `port` el codi de la cançó. Sense `crida`, només serveix per a les cançons que ja són dins dels blocs inicials; amb `crida`, el codi es passa a la rutina de so del joc, que puja la cançó si cal.
 */
class DriverSnesAuto(override val nom: String, val titol: String, val crc: Long, val blocs: IntArray, val exec: Int, val port: Int, val codis: IntArray, noms: List<String>,
                     val crida: Int = -1, val ini: IntArray = IntArray(0), val iniCrida: Int = -1, val seq: IntArray = IntArray(0)) : SnesDriver {
    override val cancons: List<String> = noms
    override fun reconeix(rom: RomSnes): Boolean = true          // el registre l'identifica pel CRC32 del fitxer
    override fun inicia(spc: SnesSpc, rom: RomSnes, id: Int) {
        if (seq.isNotEmpty()) { SeqSnes.executa(seq, spc, rom, codis[(id - 1).coerceIn(0, codis.size - 1)]); return }
        for (k in 0 until blocs.size / 3) {
            val pos = blocs[3 * k]; val adr = blocs[3 * k + 1]; val len = blocs[3 * k + 2]
            if (pos < 0 || pos + len > rom.d.size) continue
            for (j in 0 until len) spc.ram[(adr + j) and 0xFFFF] = rom.d[pos + j]
        }
        // sense blocs (Final Fight 3), el motor el puja la rutina d'inici del joc a la ROM d'arrencada de l'SPC700: la de la consola, que arrenca a $0000 i hi arriba sola
        if (blocs.isEmpty()) repeat(100_000) { spc.provaPas() }
        else {
            spc.arrenca(exec)
            spc.executa(ShortArray(2 * 24000), 24000)                       // el motor s'inicia sol (passa de sobres els 20000 mostres que fan servir els ports pendents)
        }
        val codi = codis[(id - 1).coerceIn(0, codis.size - 1)]
        if (crida >= 0) {
            // amb la rutina de so del mateix joc (CPU 65816): els codis d'inici (p. ex. la pujada del motor) i després el de la cançó, que la rutina puja si cal i demana
            val c = Cpu65816(SnesPrincipal(rom, spc))
            for (x in ini) if (!AnalitzadorSnes.cridaRutina(c, spc, if (iniCrida >= 0) iniCrida else crida, x)) return
            spc.executa(ShortArray(2 * AnalitzadorSnes.ESPERA), AnalitzadorSnes.ESPERA)
            AnalitzadorSnes.cridaRutina(c, spc, crida, codi)
        } else spc.escriuPort(port and 3, codi)
    }
}
