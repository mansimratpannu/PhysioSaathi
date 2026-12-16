package com.physiosaathi.account

import androidx.annotation.StringRes
import com.physiosaathi.R

/**
 * The questions offered for recovering a forgotten password.
 *
 * The STABLE ID is stored, not the sentence. Somebody who signs up in Punjabi and later
 * switches the app to Hindi must still be asked their question in the language they are now
 * reading, and storing the sentence itself would ask them in the old one forever.
 *
 * The questions are chosen to have one unchanging answer a Punjabi family would share: not a
 * first car or a mother's maiden name, which are a different country's assumptions.
 */
object SecurityQuestions {

    data class Question(val id: String, @StringRes val textRes: Int)

    val ALL = listOf(
        Question("birth_village", R.string.auth_q_birth_village),
        Question("first_school", R.string.auth_q_first_school),
        Question("eldest_sibling", R.string.auth_q_eldest_sibling),
        Question("childhood_friend", R.string.auth_q_childhood_friend),
    )

    val DEFAULT = ALL.first()

    /**
     * The string for a stored id, or null if the id is not one of ours.
     *
     * Null is not an error: an account made by a later version, or by hand, may hold a
     * question we do not know, and the screen then shows the stored text as it stands rather
     * than refusing to let anybody in.
     */
    @StringRes
    fun textRes(id: String): Int? = ALL.firstOrNull { it.id == id }?.textRes
}
