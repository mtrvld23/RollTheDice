package com.rollthedice.data

import com.rollthedice.engine.DieRoll
import com.rollthedice.engine.DieType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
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

    @Test
    fun clearEmptiesOnlyOneHistory() = runBlocking {
        val dir = Files.createTempDirectory("history").toFile()
        val store = HistoryStore(dir)
        store.append("d6", listOf(DieRoll(DieType.D6, 3)))
        store.append("d20", listOf(DieRoll(DieType.D20, 7)))
        store.clear("d6")
        assertEquals(emptyList<List<DieRoll>>(), store.load("d6"))
        // The file stays, so the old result is not seeded back.
        store.seed("d6", listOf(listOf(DieRoll(DieType.D6, 4))))
        assertEquals(emptyList<List<DieRoll>>(), store.load("d6"))
        assertEquals(listOf(listOf(DieRoll(DieType.D20, 7))), store.load("d20"))
        dir.deleteRecursively()
        Unit
    }

    @Test
    fun setNamesSurviveEncoding() {
        val names = mapOf("d6x2-d20x1" to "Fire = ice; 100%\nnext", "d4x3" to "Моя сборка")
        assertEquals(names, StatsRepository.decodeNames(StatsRepository.encodeNames(names)))
        assertEquals(emptyMap<String, String>(), StatsRepository.decodeNames(null))
        assertEquals(emptyMap<String, String>(), StatsRepository.decodeNames(""))
    }

    @Test
    fun defaultNamesFollowTheLanguage() {
        // Stored names equal to the default of any language are read as "no name" (shown localized).
        val stored = StatsRepository.encodeNames(
            mapOf("a" to "Новая сборка", "b" to "New set", "c" to "新しいセット", "d" to "Dva kubika", "e" to " New set "),
        )
        assertEquals(mapOf("d" to "Dva kubika"), StatsRepository.decodeNames(stored))
        assertTrue(StatsRepository.isDefaultName(""))
        assertTrue(StatsRepository.isDefaultName("   "))
        assertFalse(StatsRepository.isDefaultName("New set 2"))
    }

    @Test
    fun everyLocaleDefaultNameIsKnown() {
        // Unit tests run in the app module directory.
        val res = File("src/main/res")
        val pattern = Regex("""<string name="set_default_name">([^<]*)</string>""")
        val names = res.listFiles { f -> f.name.startsWith("values") }!!
            .mapNotNull { File(it, "strings.xml").takeIf(File::exists) }
            .mapNotNull { pattern.find(it.readText())?.groupValues?.get(1) }
        assertEquals(11, names.size)
        for (n in names) assertTrue(n, StatsRepository.isDefaultName(n))
    }

    @Test
    fun numberedDefaultNamesAreStoredWithoutLanguage() {
        val stored = StatsRepository.numberedDefault(3)
        assertEquals(stored, StatsRepository.normalizeName("New set 3"))
        assertEquals(stored, StatsRepository.normalizeName("Новая сборка 3"))
        assertEquals(3, StatsRepository.defaultNumber(stored))
        assertEquals("My set 3", StatsRepository.normalizeName("My set 3"))
        assertEquals(null, StatsRepository.defaultNumber("New set 3"))
        val decoded = StatsRepository.decodeNames(StatsRepository.encodeNames(mapOf("a" to "Neues Set 2", "b" to "Mine")))
        assertEquals(StatsRepository.numberedDefault(2), decoded["a"])
        assertEquals("Mine", decoded["b"])
    }
}
