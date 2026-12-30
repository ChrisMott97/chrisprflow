package app.dictation

import android.content.Context
import java.io.File
import java.io.IOException

/** The texts of recordings that could only be sent later. The app shows them, because a notification is easily lost. */
object Recovered {
    /** [at] is when it was recorded, in milliseconds since 1970. */
    class Note(val at: Long, val text: String)

    private const val MAX = 20

    fun dir(ctx: Context) = File(ctx.filesDir, "recovered")

    /** Stores [text] under the [name] of its recording. Throws an [IOException] when that fails. */
    fun add(dir: File, name: String, text: String) {
        dir.mkdirs()
        val tmp = File(dir, "$name.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(File(dir, "$name.txt"))) throw IOException("cannot save the text")
        files(dir).drop(MAX).forEach { it.delete() }
    }

    /** The newest recording first. */
    fun list(dir: File): List<Note> = files(dir).map { Note(at(it), it.readText()) }

    private fun files(dir: File) = dir.listFiles().orEmpty().filter { it.extension == "txt" }.sortedByDescending(::at)

    // A recording is named after the time it started.
    private fun at(f: File) = f.nameWithoutExtension.toLongOrNull() ?: f.lastModified()
}
