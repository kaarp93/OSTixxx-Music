package cat.gbdsmixxx

import java.io.File
import java.io.RandomAccessFile

/** Exportació d'una cançó a WAV (PCM de 16 bits estèreo, a la freqüència del motor): volta a volta fins a les que es demanen i, al final, un fos. Kotlin pur: es prova a la JVM. */
object ExportaWav {
    /** Sense bucle conegut ni final, els segons que es graven abans del fos. */
    const val SENSE_BUCLE_S = 180
    /** Per molt llarg que sigui el bucle, no es grava més que això (ocupa uns 7,5 MB per minut a 32 kHz). */
    const val MAXIM_S = 1800
    /** `segons` gravats i com ha acabat: 0 = voltes fetes i fos, 1 = la cançó s'ha acabat sola, 2 = no se sap on fa el bucle (temps fix i fos). */
    class Resultat(val segons: Int, val final: Int)

    private fun cap(bytes: Long, fs: Int): ByteArray {
        val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt((36 + bytes).toInt()).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2).putInt(fs).putInt(fs * 4).putShort(4).putShort(16)
        b.put("data".toByteArray()).putInt(bytes.toInt())
        return b.array()
    }

    /**
     * Escriu `si` (acabat de crear) a `f`. `cad`: cadena d'efectes ja configurada, o null. `prog` rep els segons gravats; si torna false es cancel·la (es torna null i `f` s'esborra).
     * Quan la cançó s'acaba sola, es treu el silenci del final (es deixa mig segon).
     */
    fun escriu(si: Sintetitzador, f: File, voltes: Int, fosS: Int, cad: CadenaEfectes? = null, prog: (Int) -> Boolean = { true }): Resultat? {
        val fs = si.taux; val buf = ShortArray(1024); val bytes = ByteArray(2048)
        var m = 0L; var fi = -1; var fosIni = -1L; val fosN = fosS.toLong() * fs; var ultimSo = 0L
        var fet = false
        try {
            RandomAccessFile(f, "rw").use { r ->
                r.setLength(0); r.write(ByteArray(44))
                val o = java.io.BufferedOutputStream(java.io.FileOutputStream(r.fd), 1 shl 16)
                while (true) {
                    if (fi < 0) {
                        // el bucle es pot saber més tard que el començament (GB, NES i SNES l'analitzen a part): es mira a cada bloc
                        if (si.voltes >= voltes) { fi = 0; fosIni = m }
                        else if (m >= SENSE_BUCLE_S.toLong() * fs && si.voltes <= 0 && si.batecMax <= 0.0 && !si.bucleSabut) { fi = 2; fosIni = m }
                        else if (m >= MAXIM_S.toLong() * fs) { fi = 2; fosIni = m }
                    }
                    if (fosIni >= 0 && m - fosIni >= fosN) break
                    if (si.acabada && m > 2L * fs) { if (fi < 0) fi = 1; break }
                    si.renderitza(buf, 512); cad?.process(buf, 512)
                    if (fosIni >= 0) for (k in 0 until 512) {
                        val g = 1f - ((m - fosIni + k).toFloat() / fosN).coerceIn(0f, 1f)
                        buf[2 * k] = (buf[2 * k] * g).toInt().toShort(); buf[2 * k + 1] = (buf[2 * k + 1] * g).toInt().toShort()
                    }
                    for (k in 0 until 1024) { val v = buf[k].toInt(); if (v > 16 || v < -16) ultimSo = m + (k shr 1); bytes[2 * k] = v.toByte(); bytes[2 * k + 1] = (v shr 8).toByte() }
                    o.write(bytes); m += 512
                    if (m % (fs / 512 * 512L) == 0L && !prog((m / fs).toInt())) return null
                }
                o.flush()
                if (fi == 1) m = minOf(m, ultimSo + fs / 2)
                r.setLength(44 + m * 4); r.seek(0); r.write(cap(m * 4, fs))
            }
            fet = true
            return Resultat((m / fs).toInt(), fi)
        } finally { if (!fet) f.delete() }
    }
}
