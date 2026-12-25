package com.c207.drive.system

import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter

class DebugRecorder(
    private val dir: File,
    private val maxBytes: Long = 2_000_000L,
    private val maxFiles: Int = 3,
    private val nowMs: () -> Long = System::currentTimeMillis
) {
    private val lock = Any()
    private var writer: BufferedWriter? = null
    private var current: File? = null
    private var seq: Long = 0L

    fun start(): File {
        synchronized(lock) {
            closeWriterLocked()
            if (!dir.exists()) dir.mkdirs()
            val file = newFileLocked()
            current = file
            writer = newWriter(file)
            pruneLocked()
            return file
        }
    }

    fun append(line: String) {
        synchronized(lock) {
            val active = current ?: return
            if (writer == null) return
            if (active.length() >= maxBytes) {
                rotateLocked()
            }
            val out = writer ?: return
            out.write(line)
            out.newLine()
            out.flush()
        }
    }

    fun stop() {
        synchronized(lock) {
            closeWriterLocked()
            current = null
        }
    }

    fun isRunning(): Boolean {
        synchronized(lock) {
            return writer != null && current != null
        }
    }

    fun currentFile(): File? {
        synchronized(lock) {
            return current
        }
    }

    private fun rotateLocked() {
        closeWriterLocked()
        val file = newFileLocked()
        current = file
        writer = newWriter(file)
        pruneLocked()
    }

    private fun newFileLocked(): File {
        seq += 1L
        val name = "session-${nowMs()}-$seq.ndjson"
        return File(dir, name)
    }

    private fun newWriter(file: File): BufferedWriter {
        return BufferedWriter(OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8))
    }

    private fun pruneLocked() {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".ndjson") }
            ?.sortedBy { it.name }
            ?: return
        val excess = files.size - maxFiles
        if (excess <= 0) return
        for (i in 0 until excess) {
            files[i].delete()
        }
    }

    private fun closeWriterLocked() {
        try {
            writer?.flush()
            writer?.close()
        } catch (_: Exception) {
            // Best-effort close; recorder must not crash caller.
        } finally {
            writer = null
        }
    }
}
