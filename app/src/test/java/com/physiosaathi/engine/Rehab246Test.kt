package com.physiosaathi.engine

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Compares the app's counting and form warnings with repetitions a physiotherapist labelled.
 * Skipped unless REHAB24_DIR names a folder holding the dataset: docs/exercise-engine.md.
 */
class Rehab246Test {

    @Test fun `counting and form warnings against labelled repetitions`() {
        val dir = System.getenv("REHAB24_DIR")
        assumeTrue("REHAB24_DIR is not set", dir != null)
        val recordings = Rehab246.load(File(dir!!))
        assertTrue("No recordings in $dir", recordings.isNotEmpty())

        println("exercise            people reps counted-once missed extra | warned on correct, on wrong")
        for ((exercise, group) in recordings.groupBy { it.exercise }) {
            val results = group.map { Rehab246.run(it) }
            val reps = results.flatMap { it.reps }
            val (correct, wrong) = reps.filter { it.counted > 0 }.partition { it.rep.correct }
            println(
                "%-19s %6d %4d %12d %6d %5d | %d of %d, %d of %d".format(
                    exercise.id,
                    reps.distinctBy { it.rep.person }.size,
                    reps.size,
                    reps.count { it.counted == 1 },
                    reps.count { it.counted == 0 },
                    results.sumOf { it.strayReps } + reps.sumOf { maxOf(0, it.counted - 1) },
                    correct.count { it.warnings.isNotEmpty() }, correct.size,
                    wrong.count { it.warnings.isNotEmpty() }, wrong.size,
                ),
            )
        }
    }
}
