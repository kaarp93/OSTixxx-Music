package cat.ostixxx.music

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import cat.gbdsmixxx.Emissora
import cat.gbdsmixxx.Portades

/**
 * Portada dibuixada per l'app per als àlbums que no en tenen: un degradat i una figura simètrica de píxels (7x7) que surten del nom, així cada joc té sempre la mateixa.
 */
class PortadaFeta private constructor(nom: String) {
    private val h = nom.hashCode()
    private val to = ((h and 0x7fffffff) % 360).toFloat()
    val fons = Brush.linearGradient(listOf(Color.hsv(to, 0.52f, 0.80f), Color.hsv((to + 24f) % 360f, 0.62f, 0.58f), Color.hsv((to + 48f) % 360f, 0.70f, 0.34f)))
    /** Files de 7 bits, simètriques: l'eix i tres columnes que es reflecteixen. */
    private val files = IntArray(7).also { fs ->
        var x = h * -1640531527 xor (h ushr 15); if (x == 0) x = 1
        for (f in 0 until 7) {
            var v = 0
            for (c in 0 until 4) {
                x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
                val llindar = if (f == 0 || f == 6 || c == 0) 38 else 66          // més ple al mig que a les vores
                if ((x ushr 8) % 100 < llindar) v = v or (1 shl c) or (1 shl (6 - c))
            }
            fs[f] = v
        }
        fs[3] = fs[3] or 0b0011100          // el centre sempre ple: una sola figura
    }
    fun pinta(d: DrawScope) = with(d) {
        val cel = maxOf(1f, Math.round(minOf(size.width, size.height) * 0.56f / 7f).toFloat())          // píxels sencers: sense ratlles entre quadrats
        val x0 = Math.round((size.width - cel * 7f) / 2f).toFloat(); val y0 = Math.round((size.height - cel * 7f) / 2f).toFloat()
        // una sola figura (no quadrat a quadrat): sense ratlles entre píxels encara que la portada s'escali o bategui
        val figura = Path(); for (f in 0 until 7) for (c in 0 until 7) if (files[f] shr c and 1 != 0) figura.addRect(Rect(Offset(x0 + c * cel, y0 + f * cel), Size(cel, cel)))
        val o = Math.round(cel * 0.45f).toFloat()
        translate(o, o) { drawPath(figura, Color.Black, alpha = 0.20f) }
        drawPath(figura, Brush.verticalGradient(listOf(Color.White, Color.White.copy(alpha = 0.72f)), startY = y0, endY = y0 + cel * 7f))
    }

    companion object {
        private fun nom(e: Emissora?) = e?.let { it.iconaNom ?: it.vista } ?: "?"
        fun de(e: Emissora?) = PortadaFeta(nom(e))
        /** Color de la portada dibuixada, per al color dinàmic de l'app. */
        fun llavor(e: Emissora): Int = Color.hsv(((nom(e).hashCode() and 0x7fffffff) % 360).toFloat(), 0.62f, 0.75f).toArgb()
    }
}

/** La portada difuminada: 24x24 punts desenfocats que, estirats, fan un fons suau. La claror es limita perquè el text s'hi llegeixi sempre. */
private fun difumina(bm: Bitmap, fosc: Boolean): Bitmap {
    val n = 24
    val p = Bitmap.createScaledBitmap(if (bm.config == Bitmap.Config.HARDWARE) bm.copy(Bitmap.Config.ARGB_8888, false) else bm, n, n, true)
    var a = IntArray(n * n); p.getPixels(a, 0, n, 0, 0, n, n)
    repeat(3) {
        val b = IntArray(n * n)
        for (y in 0 until n) for (x in 0 until n) {
            var r = 0; var g = 0; var bl = 0; var q = 0
            for (dy in -2..2) for (dx in -2..2) {
                val c = a[(y + dy).coerceIn(0, n - 1) * n + (x + dx).coerceIn(0, n - 1)]
                if (c ushr 24 < 128) continue          // icones amb transparència: només compten els píxels plens
                r += c shr 16 and 255; g += c shr 8 and 255; bl += c and 255; q++
            }
            b[y * n + x] = if (q == 0) 0 else (255 shl 24) or (r / q shl 16) or (g / q shl 8) or (bl / q)
        }
        a = b
    }
    val hsv = FloatArray(3)
    for (i in a.indices) if (a[i] ushr 24 != 0) {
        android.graphics.Color.colorToHSV(a[i], hsv)
        hsv[1] = (hsv[1] * 1.25f).coerceAtMost(if (fosc) 0.9f else 0.55f); hsv[2] = if (fosc) hsv[2].coerceAtMost(0.44f) else hsv[2].coerceAtLeast(0.85f)
        a[i] = android.graphics.Color.HSVToColor(hsv)
    }
    return Bitmap.createBitmap(a, n, n, Bitmap.Config.ARGB_8888)
}

/**
 * Fons amb la portada difuminada que es fon cap avall amb el fons de l'app (`fins` = fracció de l'alçada on ja no es veu). Sense portada, el color de la dibuixada.
 * A AMOLED no es dibuixa mai: el fons és negre pur.
 */
@Composable
fun FonsPortada(e: Emissora?, forca: Float, fins: Float, mod: Modifier = Modifier) {
    if (M.amoled) return
    val fosc = M.fosc; val ctx = LocalContext.current
    Crossfade(e, mod.fillMaxSize(), tween(600), label = "fons") { x ->
        val bm = x?.let { Portades.bitmap(ctx, it) }
        if (x != null && (bm != null || Portades.sabuda(x))) {
            val img = remember(bm, fosc) { bm?.let { difumina(it, fosc).asImageBitmap() } }
            val col = remember(x.nom) { Color(PortadaFeta.llavor(x)) }
            Box(Modifier.fillMaxSize().drawBehind {
                val alt = size.height * fins
                if (img != null) drawImage(img, dstOffset = IntOffset.Zero, dstSize = IntSize(size.width.toInt() + 1, alt.toInt()), alpha = forca, filterQuality = FilterQuality.Medium)
                else drawRect(col, size = Size(size.width, alt), alpha = forca * 0.6f)
                drawRect(Brush.verticalGradient(0f to M.fons.copy(alpha = 0f), 0.45f to M.fons.copy(alpha = 0.35f), 1f to M.fons, endY = alt), size = Size(size.width, alt + 1f))
            })
        }
    }
}
