package com.physiosaathi.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.text.input.ImeAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.physiosaathi.ui.theme.PhysioTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp")
class PhysioFieldTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `next goes past the button inside a field to the field below`() {
        rule.setContent {
            PhysioTheme(animationsOn = false) {
                Column {
                    PhysioField(
                        "", {},
                        trailingIcon = { TextButton(onClick = {}) { Text("Show") } },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    )
                    PhysioField("", {}, singleLine = true)
                }
            }
        }
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performClick()
        fields[0].performImeAction()
        fields[1].assertIsFocused()
    }
}
