package com.physiosaathi.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.physiosaathi.R
import com.physiosaathi.util.AppLanguage

/**
 * Radio list of languages. Each language name is written in its own script
 * (so a Punjabi reader can find "ਪੰਜਾਬੀ" even if the app is in English).
 * Choosing one immediately switches the whole app.
 */
@Composable
fun LanguagePicker(modifier: Modifier = Modifier) {
    RadioOptions(
        options = AppLanguage.entries,
        selected = AppLanguage.current(),
        label = { language ->
            when (language) {
                AppLanguage.SYSTEM -> stringResource(R.string.language_system)
                AppLanguage.ENGLISH -> stringResource(R.string.lang_english)
                AppLanguage.PUNJABI -> stringResource(R.string.lang_punjabi)
                AppLanguage.HINDI -> stringResource(R.string.lang_hindi)
            }
        },
        onSelect = { AppLanguage.apply(it) },
        modifier = modifier,
    )
}
