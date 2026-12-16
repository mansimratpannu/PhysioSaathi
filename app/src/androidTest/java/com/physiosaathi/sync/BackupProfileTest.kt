package com.physiosaathi.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.data.db.BackupSnapshot
import com.physiosaathi.domain.Goal
import com.physiosaathi.domain.Mobility
import com.physiosaathi.domain.PainAtRest
import com.physiosaathi.domain.PatientProfile
import com.physiosaathi.domain.RecoveryStage
import com.physiosaathi.engine.BodyPart
import com.physiosaathi.engine.Side
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The patient's own details surviving a backup and a restore.
 *
 * Instrumented rather than a plain unit test because `org.json` is a stub on the JVM: every
 * method throws, so a round trip here would pass by doing nothing at all.
 */
@RunWith(AndroidJUnit4::class)
class BackupProfileTest {

    private val empty = BackupSnapshot(
        planExercises = emptyList(),
        medicines = emptyList(),
        sessions = emptyList(),
        doseLogs = emptyList(),
        walks = emptyList(),
        daySteps = emptyList(),
    )

    private fun roundTrip(profile: BackupProfile): BackupProfile? =
        BackupJson.readProfile(JSONObject(BackupJson.write(empty, profile, 1_000L).toString()))

    @Test
    fun a_full_profile_comes_back_unchanged() {
        val sent = BackupProfile(
            patientName = "Harpreet",
            doctorName = "Dr Kaur",
            nextVisitEpochDay = 20_400L,
            lastVisitEpochDay = 20_300L,
            stepGoal = 4_500,
            strideCm = 68.5f,
            profile = PatientProfile(
                goal = Goal.RECOVER,
                ageYears = 61,
                heightCm = 164,
                weightKg = 72.5f,
                affectedAreas = setOf(BodyPart.KNEE, BodyPart.HIP),
                affectedSide = Side.LEFT,
                painAtRest = PainAtRest.SOME,
                stage = RecoveryStage.FRESH,
                mobility = Mobility.STANDS_WITH_SUPPORT,
                unsteady = true,
            ),
        )
        val back = roundTrip(sent)
        assertEquals(sent, back)
    }

    @Test
    fun a_name_in_gurmukhi_survives() {
        val back = roundTrip(BackupProfile(patientName = "ਹਰਪ੍ਰੀਤ ਸਿੰਘ", doctorName = "ਡਾਕਟਰ ਕੌਰ"))
        assertEquals("ਹਰਪ੍ਰੀਤ ਸਿੰਘ", back?.patientName)
        assertEquals("ਡਾਕਟਰ ਕੌਰ", back?.doctorName)
    }

    @Test
    fun a_patient_who_entered_almost_nothing_round_trips_as_nothing() {
        // Everything optional is optional. Nulls must come back as nulls, not as zeros, or a
        // restore would invent an age of 0 and a height of 0 and recommend from them.
        val back = roundTrip(BackupProfile())
        assertNull(back?.profile?.goal)
        assertNull(back?.profile?.ageYears)
        assertNull(back?.profile?.heightCm)
        assertNull(back?.profile?.weightKg)
        assertNull(back?.strideCm)
        assertNull(back?.nextVisitEpochDay)
        assertNull(back?.lastVisitEpochDay)
        assertEquals("", back?.patientName)
        assertTrue(back?.profile?.affectedAreas?.isEmpty() == true)
    }

    @Test
    fun a_backup_with_no_profile_in_it_reads_as_null() {
        // What every backup made before this change looks like. It must restore the plan and
        // leave the details on the phone alone, not wipe them.
        val old = JSONObject().put(Backup.Keys.FORMAT_VERSION, Backup.FORMAT).put(Backup.Keys.UPDATED_AT, 1L)
        assertNull(BackupJson.readProfile(old))
    }

    @Test
    fun a_body_part_this_version_does_not_know_is_skipped_not_fatal() {
        // A newer app adds BodyPart.WRIST and backs up. This one must still read the rest.
        val json = JSONObject(BackupJson.write(empty, BackupProfile(patientName = "Jo"), 1L).toString())
        json.getJSONObject(Backup.Keys.PROFILE)
            .put("affectedAreas", org.json.JSONArray().put("KNEE").put("WRIST"))
        val back = BackupJson.readProfile(json)
        assertEquals(setOf(BodyPart.KNEE), back?.profile?.affectedAreas)
        assertEquals("Jo", back?.patientName)
    }

    @Test
    fun an_unknown_enum_falls_back_rather_than_throwing() {
        val json = JSONObject(BackupJson.write(empty, BackupProfile(), 1L).toString())
        json.getJSONObject(Backup.Keys.PROFILE).put("stage", "SOMETHING_NEW").put("mobility", "?")
        val back = BackupJson.readProfile(json)
        assertEquals(RecoveryStage.UNKNOWN, back?.profile?.stage)
        assertEquals(Mobility.STANDS_FREELY, back?.profile?.mobility)
    }

    @Test
    fun the_backup_still_carries_no_password() {
        val json = BackupJson.write(empty, BackupProfile(patientName = "Jo"), 1L).toString()
        for (forbidden in listOf("password", "passwordHash", "securityAnswer", "salt")) {
            assertTrue("a backup must not contain $forbidden", !json.contains(forbidden, ignoreCase = true))
        }
    }
}
