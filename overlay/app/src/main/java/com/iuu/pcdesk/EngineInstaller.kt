package com.iuu.pcdesk

import android.app.Activity
import android.content.Context
import com.winlator.container.Container
import com.winlator.container.ContainerManager
import com.winlator.core.Callback
import com.winlator.core.DefaultVersion
import com.winlator.core.FileUtils
import com.winlator.core.TarCompressorUtils
import com.winlator.xenvironment.RootFS
import com.winlator.xenvironment.RootFSInstaller
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/** Instala o motor (Wine + Box64) dentro do PC Desk, sem abrir as telas do Winlator. */
object EngineInstaller {
    fun isInstalled(act: Activity): Boolean {
        val r = RootFS.find(act)
        return r.isValid() && r.getVersion() >= RootFSInstaller.LATEST_VERSION.toInt() &&
            ContainerManager(act).getContainers().isNotEmpty()
    }

    private fun clearRootDir(rootDir: File) {
        if (rootDir.isDirectory) {
            val files = rootDir.listFiles() ?: return
            for (f in files) {
                if (f.isDirectory && (f.name == "home" || f.name == "opt")) {
                    if (f.name == "opt") {
                        for (o in f.listFiles() ?: emptyArray()) if (o.name != "installed-wine") FileUtils.delete(o)
                    }
                    continue
                }
                FileUtils.delete(f)
            }
        } else rootDir.mkdirs()
    }

    fun install(act: Activity, onProgress: (Int, String) -> Unit, onDone: (Boolean, String) -> Unit) {
        val rootFS = RootFS.find(act)
        val rootDir = rootFS.getRootDir()
        val ed = act.getSharedPreferences(act.packageName + "_preferences", Context.MODE_PRIVATE).edit()
        ed.putString("box64_version", DefaultVersion.BOX64)
        ed.remove("current_box64_version")
        ed.remove("current_graphics_driver")
        ed.apply()
        Thread {
            try {
                val need = !rootFS.isValid() || rootFS.getVersion() < RootFSInstaller.LATEST_VERSION.toInt()
                if (need) {
                    clearRootDir(rootDir)
                    val total = TarCompressorUtils.getContentLength(TarCompressorUtils.Type.ZSTD, act, RootFSInstaller.FILENAME, rootDir)
                    val sum = AtomicLong()
                    val ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, act, RootFSInstaller.FILENAME, rootDir,
                        TarCompressorUtils.OnExtractFileListener { file, size ->
                            if (size > 0 && total > 0) {
                                val p = (sum.addAndGet(size) * 100 / total).toInt().coerceIn(0, 95)
                                act.runOnUiThread { onProgress(p, "Instalando o motor Wine...") }
                            }
                            file
                        })
                    if (!ok) {
                        act.runOnUiThread { onDone(false, "Não foi possível instalar o motor.") }
                        return@Thread
                    }
                    rootFS.createRFSVersionFile(RootFSInstaller.LATEST_VERSION.toInt())
                }
                act.runOnUiThread {
                    onProgress(96, "Preparando o ambiente de jogos...")
                    val mgr = ContainerManager(act)
                    if (mgr.getContainers().isNotEmpty()) onDone(true, "")
                    else {
                        val data = JSONObject()
                        data.put("name", "PC Desk")
                        mgr.createContainerAsync(data, Callback<Container> { c ->
                            if (c != null) onDone(true, "") else onDone(false, "Não foi possível preparar o ambiente.")
                        })
                    }
                }
            } catch (e: Exception) {
                act.runOnUiThread { onDone(false, "Erro: " + e.message) }
            }
        }.start()
    }
}
