package com.rollthedice.data

import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class HistoryStoreTest {

    @Test
    fun appendLoadSeedAndClear() = runBlocking {
        val dir = Files.createTempDirectory("history").toFile()
        val store = HistoryStore(dir)
        assertNull(store.load("d6"))

        store.seed("d6", listOf(listOf(DieRoll(DieType.D6, 2))))
        store.seed("d6", listOf(listOf(DieRoll(DieType.D6, 5)))) // already exists: ignored
        repeat(5000) { store.append("d6", listOf(DieRoll(DieType.D6, it % 6 + 1))) }
        val set = listOf(DieRoll(DieType.D6, 1), DieRoll(DieType.D20, 20))
        store.append("set_d6x1-d20x1", set)

        val d6 = store.load("d6")!!
        assertEquals(5001, d6.size)
        assertEquals(listOf(DieRoll(DieType.D6, 2)), d6.first())
        assertEquals(listOf(DieRoll(DieType.D6, 5000 % 6)), d6.last())
        assertEquals(listOf(set), store.load("set_d6x1-d20x1"))

        store.delete("set_d6x1-d20x1")
        assertNull(store.load("set_d6x1-d20x1"))
        store.clearAll()
        assertEquals(emptyList<List<DieRoll>>(), store.load("d6"))
        dir.deleteRecursively()
        Unit
    }
}
