package com.physiosaathi.sync

import com.physiosaathi.account.AccountRole.DOCTOR
import com.physiosaathi.account.AccountRole.FAMILY
import com.physiosaathi.account.AccountRole.PATIENT
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareIdTest {

    private val random = Random(7)
    private fun patientId() = ShareId.generate(PATIENT, random::nextInt)!!

    /** The same shapes firestore.rules insists on. */
    @Test
    fun `IDs have the shape the rules accept`() {
        repeat(500) {
            assertTrue(patientId().matches(Regex("^PT-[2-9A-HJKMNP-Z]{4}-[2-9A-HJKMNP-Z]{4}$")))
            assertTrue(
                ShareId.generate(DOCTOR, random::nextInt)!!
                    .matches(Regex("^DR-[2-9A-HJKMNP-Z]{4}-[2-9A-HJKMNP-Z]{4}$")),
            )
        }
        assertNull("a family member has none", ShareId.generate(FAMILY, random::nextInt))
    }

    @Test
    fun `an ID is read however it is typed`() {
        val id = patientId()
        listOf(id, id.lowercase(), id.replace("-", ""), id.replace("-", " "), " $id ", id.drop(3)).forEach {
            assertEquals(id, ShareId.parse(it, PATIENT))
        }
    }

    @Test
    fun `the example on the screen is a real ID`() = assertNotNull(ShareId.parse(ShareId.EXAMPLE, PATIENT))

    @Test
    fun `any one wrong character is caught`() {
        repeat(20) {
            val id = patientId()
            for (at in 3 until id.length) {
                if (id[at] == '-') continue
                ShareId.ALPHABET.filter { it != id[at] }.forEach { wrong ->
                    assertNull(ShareId.parse(id.replaceRange(at, at + 1, wrong.toString()), PATIENT))
                }
            }
        }
    }

    @Test
    fun `two neighbours swapped are caught`() {
        repeat(200) {
            val code = patientId().drop(3).replace("-", "")
            for (at in 0 until code.length - 1) {
                if (code[at] == code[at + 1]) continue
                val swapped = code.toCharArray().also { it[at] = code[at + 1]; it[at + 1] = code[at] }
                assertNull("$code at $at", ShareId.parse(String(swapped), PATIENT))
            }
        }
    }

    @Test
    fun `a doctor's ID is not a patient's, and nonsense is nobody's`() {
        assertNull(ShareId.parse(ShareId.generate(DOCTOR, random::nextInt)!!, PATIENT))
        listOf("", "PT", "PT-7K4M", "7K4M-2QXX-2", "PT-7K4M-2QX0", "ਪਟ-7K4M-2QXX").forEach {
            assertNull(it, ShareId.parse(it, PATIENT))
        }
    }
}
