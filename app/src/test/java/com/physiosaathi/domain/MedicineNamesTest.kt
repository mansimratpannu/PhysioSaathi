package com.physiosaathi.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MedicineNamesTest {

    @Test
    fun `nothing is suggested before the patient types`() {
        assertEquals(emptyList<String>(), MedicineNames.search(""))
        assertEquals(emptyList<String>(), MedicineNames.search("   "))
    }

    @Test
    fun `typing the start of a name finds it, whatever the case`() {
        assertEquals("Paracetamol", MedicineNames.search("parac").first())
        assertEquals("Paracetamol", MedicineNames.search("PARAC").first())
    }

    @Test
    fun `a brand name finds the brand with its generic name`() {
        assertTrue("Crocin (Paracetamol)" in MedicineNames.search("croc"))
        assertTrue("Shelcal (Calcium + Vitamin D3)" in MedicineNames.search("shel"))
    }

    @Test
    fun `every typed word must match`() {
        val results = MedicineNames.search("calcium d3")
        assertTrue(results.isNotEmpty())
        assertTrue(results.all { it.contains("calcium", ignoreCase = true) && it.contains("d3", ignoreCase = true) })
    }

    @Test
    fun `names with a word starting with the text come first`() {
        val results = MedicineNames.search("d3", limit = 20)
        val firstContainsOnly = results.indexOfFirst { name ->
            name.lowercase().split(' ', '(', ')', '+', '-').none { it.startsWith("d3") }
        }
        if (firstContainsOnly >= 0) {
            assertTrue(results.drop(firstContainsOnly).none { name ->
                name.lowercase().split(' ', '(', ')', '+', '-').any { it.startsWith("d3") }
            })
        }
    }

    @Test
    fun `a name already filled in in full suggests nothing more`() {
        assertEquals(emptyList<String>(), MedicineNames.search("Pantoprazole"))
        assertEquals(emptyList<String>(), MedicineNames.search("pantoprazole "))
    }

    @Test
    fun `unknown text gives no suggestions and the patient types their own`() {
        assertEquals(emptyList<String>(), MedicineNames.search("zzqx"))
    }

    @Test
    fun `at most the limit is returned`() {
        assertTrue(MedicineNames.search("a").size <= 6)
        assertEquals(2, MedicineNames.search("a", limit = 2).size)
    }

    @Test
    fun `the list holds names only, no doses or strengths`() {
        val strength = Regex("""\b\d+\s*(mg|mcg|ml|g|iu)\b""", RegexOption.IGNORE_CASE)
        MedicineNames.ALL.forEach { name ->
            assertFalse("$name looks like a dose", strength.containsMatchIn(name))
            assertFalse("$name mentions tablets", name.contains("tablet", ignoreCase = true))
        }
    }

    @Test
    fun `no name is listed twice`() {
        assertEquals(MedicineNames.ALL.size, MedicineNames.ALL.map { it.lowercase() }.toSet().size)
    }

    @Test
    fun `the list covers what is usually prescribed after an injury`() {
        listOf("Paracetamol", "Diclofenac", "Pantoprazole", "Thiocolchicoside", "Calcium + Vitamin D3", "Cholecalciferol (Vitamin D3)")
            .forEach { assertTrue("$it is missing", it in MedicineNames.ALL) }
    }
}
