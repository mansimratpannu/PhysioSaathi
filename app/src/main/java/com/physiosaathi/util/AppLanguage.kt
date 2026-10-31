package com.physiosaathi.util

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * The in-app language picker.
 *
 * AppCompatDelegate.setApplicationLocales() changes the language for this app only
 * and remembers the choice (on Android 13+ the system stores it; on older phones
 * AppCompat stores it thanks to the "autoStoreLocales" entry in the manifest).
 * The screen is recreated automatically in the new language.
 */
enum class AppLanguage(val tag: String) {
    SYSTEM(""),      // follow the phone's language
    ENGLISH("en"),
    PUNJABI("pa"),
    HINDI("hi");

    companion object {
        /** Which language the app is using right now. */
        fun current(): AppLanguage {
            val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
            if (tags.isEmpty()) return SYSTEM
            val first = tags.substringBefore(',').substringBefore('-')
            return entries.firstOrNull { it.tag == first } ?: SYSTEM
        }

        fun apply(language: AppLanguage) {
            val locales = if (language == SYSTEM) {
                LocaleListCompat.getEmptyLocaleList()
            } else {
                LocaleListCompat.forLanguageTags(language.tag)
            }
            AppCompatDelegate.setApplicationLocales(locales)
        }
    }
}
