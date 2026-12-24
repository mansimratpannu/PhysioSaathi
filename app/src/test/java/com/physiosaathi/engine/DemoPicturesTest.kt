package com.physiosaathi.engine

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The exercise pictures are made outside the app (tools/demo-figure), from a file of the app's
 * own poses. This keeps the two together: change an angle and the pictures must be made again.
 */
class DemoPicturesTest {

    private val file = File("../tools/demo-figure/poses.json")

    @Test
    fun `the pictures were made from the angles the app uses now`() {
        val now = poses()
        if (System.getenv("DEMO_POSES") == "write") file.writeText(now)
        assertTrue(
            "An exercise's angles changed. Make its pictures again: tools/demo-figure/README.md",
            file.readText() == now,
        )
    }

    @Test
    fun `every exercise has its pictures, and none is left over`() {
        val made = File("src/main/res/drawable-nodpi").list().orEmpty()
            .filter { it.startsWith("figure_") }.map { it.removePrefix("figure_").removeSuffix(".webp") }
        assertEquals((Exercises.ALL.map { it.id } + "step_jack_right").sorted(), made.sorted())
    }

    private fun poses(): String = Exercises.ALL.joinToString(",\n", "{", "}\n") { exercise ->
        val front = DemoPoses.drawnFromFront(exercise)
        val frames = (0 until DemoPoses.PICTURES).joinToString(",") { n ->
            val pose = DemoPoses.poseAt(exercise, n / (DemoPoses.PICTURES - 1f))
            val points = DemoPoses.landmarks(pose, front)
                .joinToString(",") { "[${short(it.x)},${short(it.y)},${short(it.visibility)}]" }
            """{"jump":${short(pose.jump)},"points":[$points]}"""
        }
        """"${exercise.id}":{"front":$front,"frames":[$frames]}"""
    }

    private fun short(value: Float): String =
        String.format(Locale.ROOT, "%.5f", value).trimEnd('0').trimEnd('.').let { if (it == "-0") "0" else it }
}
