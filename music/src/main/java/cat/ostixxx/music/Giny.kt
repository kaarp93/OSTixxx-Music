package cat.ostixxx.music

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import android.widget.RemoteViews
import cat.gbdsmixxx.App
import cat.gbdsmixxx.RadioMotor
import cat.gbdsmixxx.t

/**
 * Giny de la pantalla d'inici: portada, cançó, joc, pausa/reprodueix i següent. S'actualitza sol quan canvia la cançó o la pausa (`RadioMotor.alEstat`), sense cap
 * actualització periòdica. Si no sona res, el botó obre l'app i continua on era (`SessioApp`).
 */
class Giny : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = programa(ctx.applicationContext)
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.action) {
            PAUSA -> if (RadioMotor.sonant) { if (RadioMotor.pausat) RadioMotor.represa() else RadioMotor.pausa() } else programa(ctx.applicationContext)          // l'app s'havia tancat: el giny es posa al dia
            SEGUENT -> if (RadioMotor.sonant) RadioMotor.salta(1) else programa(ctx.applicationContext)
            else -> super.onReceive(ctx, i)
        }
    }

    companion object {
        private const val PAUSA = "cat.ostixxx.music.GINY_PAUSA"
        private const val SEGUENT = "cat.ostixxx.music.GINY_SEGUENT"
        const val CONTINUA = "continua"
        private val exec = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "giny").also { it.isDaemon = true } }

        /** Torna a dibuixar els ginys (fora del fil principal: la portada es llegeix del disc). */
        fun programa(ctx: Context) { exec.execute { try { actualitza(ctx) } catch (e: Throwable) { } } }

        private fun ordre(ctx: Context, accio: String, codi: Int) =
            PendingIntent.getBroadcast(ctx, codi, Intent(ctx, Giny::class.java).setAction(accio), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        private fun obre(ctx: Context, continua: Boolean) =
            PendingIntent.getActivity(ctx, if (continua) 13 else 14, Intent(ctx, MusicActivity::class.java).setAction(Intent.ACTION_MAIN).putExtra(CONTINUA, continua), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        private fun actualitza(ctx: Context) {
            val m = AppWidgetManager.getInstance(ctx) ?: return
            val ids = m.getAppWidgetIds(ComponentName(ctx, Giny::class.java))
            if (ids.isNotEmpty()) m.updateAppWidget(ids, vista(ctx))
        }

        fun vista(ctx: Context): RemoteViews {
            val v = RemoteViews(ctx.packageName, R.layout.giny)
            val sona = RadioMotor.sonant; val b = App.bib
            v.setTextViewText(R.id.giny_titol, if (sona) RadioMotor.titol else "OSTixxx Music")
            val joc = if (sona) b?.emissores?.firstOrNull { it.nom == cat.gbdsmixxx.Reprod.joc }?.let { jocDeCanco(b, it, RadioMotor.seqActual)?.vista } ?: "" else t("Toca ▶ per continuar on eres")
            v.setTextViewText(R.id.giny_joc, joc)
            val bm = if (sona) portada(ctx) else null
            if (bm != null) v.setImageViewBitmap(R.id.giny_portada, bm) else v.setImageViewResource(R.id.giny_portada, R.mipmap.ic_launcher)
            val pausat = !sona || RadioMotor.pausat
            v.setImageViewResource(R.id.giny_play, if (pausat) R.drawable.giny_play else R.drawable.giny_pausa)
            v.setContentDescription(R.id.giny_play, if (pausat) t("Reprodueix") else t("Pausa")); v.setContentDescription(R.id.giny_seguent, t("Següent"))
            v.setViewVisibility(R.id.giny_seguent, if (sona) View.VISIBLE else View.GONE)
            v.setOnClickPendingIntent(R.id.giny_play, if (sona) ordre(ctx, PAUSA, 11) else obre(ctx, true))
            v.setOnClickPendingIntent(R.id.giny_seguent, ordre(ctx, SEGUENT, 12))
            v.setOnClickPendingIntent(R.id.giny_arrel, obre(ctx, false))
            return v
        }

        /** La portada de libretro o la icona de la ROM, a la mida del giny (un `RemoteViews` no pot portar imatges grans). */
        private fun portada(ctx: Context): Bitmap? {
            RadioMotor.portadaNom?.let { n ->
                val f = java.io.File(ctx.filesDir, "libretro/art/$n.jpg")
                if (f.exists()) android.graphics.BitmapFactory.decodeFile(f.path)?.let { b -> val k = 192f / maxOf(b.width, b.height); return if (k < 1f) Bitmap.createScaledBitmap(b, maxOf(1, (b.width * k).toInt()), maxOf(1, (b.height * k).toInt()), true) else b }
            }
            val p = RadioMotor.icona ?: return null
            return Bitmap.createScaledBitmap(Bitmap.createBitmap(p, 32, 32, Bitmap.Config.ARGB_8888), 192, 192, false)
        }
    }
}
