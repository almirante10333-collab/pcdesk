package com.iuu.pcdesk

import android.app.Activity
import android.content.Intent
import com.winlator.XServerDisplayActivity
import com.winlator.container.ContainerManager
import java.io.File

/** Abre um .exe com o motor (Wine + Box64) que vai dentro deste app. */
object ExeRunner {
    /** Devolve um aviso para mostrar na tela, ou "" se o programa foi aberto. */
    fun run(act: Activity, f: File, cpuCount: Int, cores: Int): String =
        try { launch(act, f, cpuCount, cores) } catch (e: Exception) { "Não foi possível abrir " + f.name + ":\n" + e.message }

    private fun launch(act: Activity, f: File, cpuCount: Int, cores: Int): String {
        if (!EngineInstaller.isInstalled(act))
            return "O motor Wine ainda não está instalado.\nAbra Configurações e toque em Instalar motor Wine."
        val c = ContainerManager(act).getContainers()[0]
        // deixa o celular inteiro visível para o Wine (a pasta Downloads já vira D:)
        val root = "/storage/emulated/0"
        var has = false
        val used = HashSet<String>()
        for (d in c.drivesIterator()) { used.add(d.letter.uppercase()); if (d.path == root) has = true }
        if (!has) {
            val letter = ('F'..'W').firstOrNull { it.toString() !in used }
            if (letter != null) c.setDrives(c.getDrives() + letter + ":" + root)
        }
        // limite de processador escolhido nas configurações do PC Desk
        if (cpuCount < cores) c.setCPUList((cores - cpuCount until cores).joinToString(",")) else c.setCPUList(null)
        c.setCPUListWoW64(c.getCPUList())
        c.saveData()
        val i = Intent(act, XServerDisplayActivity::class.java)
        i.putExtra("container_id", c.id)
        i.putExtra("exec_path", f.absolutePath)
        act.startActivity(i)
        return ""
    }
}
