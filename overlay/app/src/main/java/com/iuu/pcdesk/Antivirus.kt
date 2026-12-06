package com.iuu.pcdesk

import java.io.File
import java.security.MessageDigest
import kotlin.math.ln

/** Antivírus básico por heurística (assinatura de teste, extensão dupla, strings de malware, entropia). */
object Antivirus {
    class Result(val level: Int, val reasons: List<String>, val sha: String) // 0 limpo, 1 suspeito, 2 perigoso

    private val strings = mapOf(
        "writeprocessmemory" to 2, "createremotethread" to 2, "virtualallocex" to 2,
        "setwindowshookex" to 1, "getasynckeystate" to 2, "urldownloadtofile" to 2,
        "vssadmin delete shadows" to 5, "powershell -enc" to 4, "-executionpolicy bypass" to 3,
        "mimikatz" to 6, "your files have been encrypted" to 6, "disableantispyware" to 3,
        "keylogger" to 3, "schtasks /create" to 2, "currentversion\\run" to 1,
        "invoke-expression" to 2, "frombase64string" to 1, "bitcoin" to 1
    )
    private val dupExt = Regex(".*\\.(pdf|jpg|jpeg|png|gif|doc|docx|xls|xlsx|txt|mp3|mp4|zip|rar)\\.(exe|scr|bat|cmd|com|vbs|js|ps1|pif)$")

    fun scan(f: File): Result {
        val why = ArrayList<String>()
        var score = 0
        val name = f.name.lowercase()
        if (dupExt.matches(name)) { score += 6; why.add("Extensão dupla enganosa") }
        else if (name.endsWith(".scr") || name.endsWith(".pif") || name.endsWith(".vbs")) { score += 3; why.add("Tipo de arquivo de risco") }
        val len = minOf(f.length(), 12L * 1024 * 1024).toInt()
        val buf = ByteArray(len)
        f.inputStream().use { s ->
            var o = 0
            while (o < len) { val n = s.read(buf, o, len - o); if (n < 0) break; o += n }
        }
        val sha = MessageDigest.getInstance("SHA-256").digest(buf).joinToString("") { "%02x".format(it) }
        val txt = String(buf, Charsets.ISO_8859_1).lowercase()
        if (txt.contains("eicar-standard-antivirus-test-file")) return Result(2, listOf("Assinatura do arquivo de teste EICAR"), sha)
        for ((k, v) in strings) if (txt.contains(k)) { score += v; why.add("Contém \"$k\"") }
        val pe = len > 2 && buf[0] == 'M'.code.toByte() && buf[1] == 'Z'.code.toByte()
        if (pe) {
            if (txt.contains("upx0") || txt.contains("upx1")) { score += 1; why.add("Executável compactado (UPX)") }
            val cnt = IntArray(256)
            for (b in buf) cnt[b.toInt() and 255]++
            var h = 0.0
            for (c in cnt) if (c > 0) { val pr = c.toDouble() / len; h -= pr * ln(pr) / ln(2.0) }
            if (h > 7.4) { score += 1; why.add("Conteúdo muito embaralhado (possível proteção)") }
        }
        val level = if (score >= 6) 2 else if (score >= 3) 1 else 0
        if (level == 0 && why.isEmpty()) why.add("Nenhum sinal de ameaça conhecido")
        return Result(level, why, sha)
    }
}
