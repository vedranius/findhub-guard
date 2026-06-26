package com.findhubguard

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Date

/** Persists uncaught exceptions (and manual error notes) to a file the user can copy. */
object CrashLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "crash.log")

    fun install(ctx: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            write(ctx, "CRASH (${t.name})", stack(e))
            prev?.uncaughtException(t, e)
        }
    }

    fun note(ctx: Context, tag: String, msg: String) = write(ctx, tag, msg)

    private fun write(ctx: Context, tag: String, body: String) {
        try {
            val f = file(ctx)
            f.appendText("\n=== ${Date()} • $tag ===\n$body\n")
            // keep last ~60KB only
            if (f.length() > 60_000) f.writeText(f.readText().takeLast(40_000))
        } catch (_: Exception) {}
    }

    private fun stack(e: Throwable): String {
        val sw = StringWriter(); e.printStackTrace(PrintWriter(sw)); return sw.toString()
    }

    fun read(ctx: Context): String =
        try { if (file(ctx).exists()) file(ctx).readText() else "" } catch (e: Exception) { "" }

    fun clear(ctx: Context) { try { file(ctx).delete() } catch (_: Exception) {} }
}
