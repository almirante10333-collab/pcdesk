package com.iuu.pcdesk

import android.content.Context
import android.net.Uri

/**
 * Ponto de ligação com o motor que roda .exe (Wine + Box64 + DXVK, como no Winlator).
 * Troque o corpo de run() pela chamada ao motor. Por enquanto só devolve um aviso.
 */
object ExeRunner {
    fun run(ctx: Context, name: String, uri: Uri): String =
        "Motor Wine/Box64 ainda não embutido.\nPrograma: $name\nLigue o motor em ExeRunner.kt"
}
