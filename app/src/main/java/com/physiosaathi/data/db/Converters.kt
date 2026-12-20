package com.physiosaathi.data.db

import androidx.room.TypeConverter
import com.physiosaathi.domain.ActivityType

/**
 * Room can only store simple values (numbers, text). These functions turn our lists
 * and maps into text and back. (Enums like Side are converted by Room automatically.)
 */
class Converters {
    /** [480, 1200] ↔ "480,1200" */
    @TypeConverter
    fun intListToText(list: List<Int>): String = list.joinToString(",")

    @TypeConverter
    fun textToIntList(text: String): List<Int> =
        if (text.isBlank()) emptyList() else text.split(",").mapNotNull { it.trim().toIntOrNull() }

    /** {"lean_forward": 2, "knee_forward": 1} ↔ "lean_forward=2;knee_forward=1" */
    @TypeConverter
    fun countsToText(map: Map<String, Int>): String = map.entries.joinToString(";") { "${it.key}=${it.value}" }

    @TypeConverter
    fun textToCounts(text: String): Map<String, Int> =
        if (text.isBlank()) emptyMap() else text.split(";").mapNotNull { part ->
            val (key, value) = part.split("=").takeIf { it.size == 2 } ?: return@mapNotNull null
            value.toIntOrNull()?.let { key to it }
        }.toMap()

    /**
     * The activity, by name.
     *
     * Room's own enum handling would do this, and did until swimming, the gym, yoga, dancing,
     * sport and "other" were taken out of the list. Its converter calls valueOf, which THROWS
     * on a name it does not recognise -- so a patient who had recorded a swim would have found
     * the app crashing on the walk list after updating. An unknown name becomes a plain walk
     * instead: the duration and the date are still theirs, and the label is the only thing
     * lost. Never replace this with Room's automatic version.
     */
    @TypeConverter
    fun activityToText(activity: ActivityType): String = activity.name

    @TypeConverter
    fun textToActivity(text: String?): ActivityType =
        ActivityType.entries.firstOrNull { it.name == text } ?: ActivityType.DEFAULT
}
