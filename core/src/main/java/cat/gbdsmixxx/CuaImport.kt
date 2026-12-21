package cat.gbdsmixxx

/** Totes les importacions (ROM, carpetes, revisió, drivers, còpies) van per aquesta cua, d'una en una: comparteixen `RomsMusica.motiu`, les taules, l'índex i la memòria. */
object CuaImport {
    private val exec = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "importa").also { it.isDaemon = true } }
    fun fes(f: () -> Unit) { exec.execute { try { f() } catch (e: Throwable) { App.traca?.invoke("import: error " + e.javaClass.simpleName + " " + (e.message ?: "").take(120)) } } }
}
