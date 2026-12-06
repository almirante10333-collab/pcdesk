package com.iuu.pcdesk

import android.app.Activity
import android.content.Intent
import com.winlator.MainActivity as WinlatorMain
import com.winlator.XServerDisplayActivity
import com.winlator.container.ContainerManager
import com.winlator.xenvironment.RootFS
import com.winlator.xenvironment.RootFSInstaller
import java.io.File

/** Liga o PCDesk ao motor do Winlator (Wine + Box64) que vai dentro deste mesmo app. */
object ExeRunner {
    /** Devolve um aviso para mostrar na tela, ou "" se o programa foi aberto. */
    fun run(act: Activity, f: File, cpuCount: Int, cores: Int): String {
        val rootFS = RootFS.find(act)
        if (!rootFS.isValid() || rootFS.getVersion().toInt() < RootFSInstaller.LATEST_VERSION.toInt()) {
            act.startActivity(Intent(act, WinlatorMain::class.java))
            return "Primeira vez: o motor Wine esta sendo instalado.\nEspere terminar, volte e abra o programa de novo."
        }
        val list = ContainerManager(act).getContainers()
        if (list.isEmpty()) {
            act.startActivity(Intent(act, WinlatorMain::class.java))
            return "Falta criar um container. No Winlator que abriu, toque no + e crie um. Depois volte e abra o programa de novo."
        }
        val c = list[0]
        // deixa o celular inteiro visivel para o Wine (alem da pasta Downloads, que ja vira D:)
        val root = "/storage/emulated/0"
        var has = false
        val used = HashSet<String>()
        for (d in c.drivesIterator()) { used.add(d.letter.uppercase()); if (d.path == root) has = true }
        if (!has) {
            val letter = ('F'..'W').firstOrNull { it.toString() !in used }
            if (letter != null) c.setDrives(c.getDrives() + letter + ":" + root)
        }
        // limite de processador escolhido nas configuracoes do PC Desk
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
