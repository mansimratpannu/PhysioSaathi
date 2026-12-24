package com.physiosaathi.ui.plan

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One set is "1 set", not "1 sets", and every language keeps its numbers in the right places. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class)
class SetsWordingTest {

    private val resources = ApplicationProvider.getApplicationContext<Context>().resources

    private fun plan(sets: Int) = resources.getQuantityString(R.plurals.plan_item_summary, sets, sets, 5, 2)
    private fun next(sets: Int) = resources.getQuantityString(R.plurals.home_next_detail, sets, sets, 5)

    @Test
    @Config(qualifiers = "en")
    fun englishSaysOneSetAndTwoSets() {
        assertEquals("1 set of 5 · 2× a day", plan(1))
        assertEquals("3 sets of 5 · 2× a day", plan(3))
        assertEquals("1 set of 5", next(1))
        assertEquals("3 sets of 5", next(3))
    }

    @Test
    @Config(qualifiers = "hi")
    fun hindiKeepsRepsBeforeSets() {
        assertEquals("5 के 1 सेट · दिन में 2 बार", plan(1))
        assertEquals("5 के 3 सेट · दिन में 2 बार", plan(3))
    }

    @Test
    @Config(qualifiers = "pa")
    fun punjabiKeepsRepsBeforeSets() {
        assertEquals("5 ਦੇ 1 ਸੈੱਟ · ਦਿਨ ਵਿੱਚ 2 ਵਾਰ", plan(1))
        assertEquals("5 ਦੇ 3 ਸੈੱਟ · ਦਿਨ ਵਿੱਚ 2 ਵਾਰ", plan(3))
    }
}
