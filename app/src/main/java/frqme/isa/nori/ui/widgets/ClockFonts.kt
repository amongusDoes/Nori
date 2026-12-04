package frqme.isa.nori.ui.widgets

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontFamily
import java.io.File

/**
 * One user-imported font for the clock. The file stays private to the app, so
 * licensed display fonts (e.g. Anurati, free for personal use only) are never
 * redistributed with the APK or the repository.
 */
object ClockFonts {
    /** Bumped on every import so clocks recompose with the new typeface. */
    var version by mutableIntStateOf(0)
        private set

    private fun file(context: Context): File =
        File(File(context.filesDir, "fonts").also { it.mkdirs() }, "clock_font")

    fun hasCustom(context: Context): Boolean = file(context).isFile

    /** Copies a .ttf/.otf from [uri] into private storage. Returns false for non-font files. */
    fun importFrom(context: Context, uri: Uri): Boolean {
        val target = file(context)
        val tmp = File(target.parentFile, "clock_font.tmp")
        val ok = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { input.copyTo(it) }
            } ?: error("no stream")
            check(looksLikeFont(tmp))
            check(runCatching { Typeface.createFromFile(tmp) }.isSuccess)
            target.delete()
            check(tmp.renameTo(target))
        }.isSuccess
        if (ok) version++ else tmp.delete()
        return ok
    }

    fun familyOrNull(context: Context): FontFamily? {
        val f = file(context)
        if (!f.isFile) return null
        return runCatching { FontFamily(Typeface.createFromFile(f)) }.getOrNull()
    }

    private fun looksLikeFont(file: File): Boolean {
        if (file.length() < 12) return false
        val head = ByteArray(4)
        file.inputStream().use { it.read(head) }
        val tag = String(head, Charsets.ISO_8859_1)
        val ttf = head[0] == 0.toByte() && head[1] == 1.toByte() && head[2] == 0.toByte() && head[3] == 0.toByte()
        return tag == "OTTO" || tag == "true" || tag == "ttcf" || ttf
    }
}
