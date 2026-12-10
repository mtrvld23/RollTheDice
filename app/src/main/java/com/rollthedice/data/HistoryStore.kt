package com.rollthedice.data

import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.RollCodec
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Full roll history: one append-only text file per die or set, one throw per line
 * ("6:3" for a single D6, "6:3,6:5,20:17" for a set). Appending a roll writes a few bytes,
 * however long the history is.
 */
class HistoryStore(private val dir: File) {

    private val mutex = Mutex()

    private fun file(key: String) = File(dir, "$key.txt")

    /** All throws for [key], oldest first; null if there is no history file yet. */
    suspend fun load(key: String): List<List<DieRoll>>? = io {
        val f = file(key)
        if (!f.exists()) null else f.readLines().mapNotNull { RollCodec.decode(it) }
    }

    suspend fun append(key: String, rolls: List<DieRoll>) = io {
        dir.mkdirs()
        file(key).appendText(RollCodec.encode(rolls) + "\n")
    }

    /** Creates the history file with [rolls] if it doesn't exist yet. */
    suspend fun seed(key: String, rolls: List<List<DieRoll>>) = io {
        val f = file(key)
        if (!f.exists()) {
            dir.mkdirs()
            f.writeText(rolls.joinToString("") { RollCodec.encode(it) + "\n" })
        }
    }

    suspend fun delete(key: String) = io { file(key).delete(); Unit }

    /** Moves the history of [from] to [to] (a set whose dice changed); an existing [to] is replaced. */
    suspend fun move(from: String, to: String) = io {
        val src = file(from)
        if (src.exists() && from != to) {
            val dst = file(to)
            dst.delete()
            src.renameTo(dst)
        }
        Unit
    }

    /** Empties the history of [key] but keeps its file, so old results are not seeded back. */
    suspend fun clear(key: String) = io {
        dir.mkdirs()
        file(key).writeText("")
    }

    /** Empties every history but keeps the files, so old results are not seeded back. */
    suspend fun clearAll() = io {
        dir.listFiles()?.forEach { if (it.isFile) it.writeText("") }
        Unit
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { mutex.withLock { block() } }
}
