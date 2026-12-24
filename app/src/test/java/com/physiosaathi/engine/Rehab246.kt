package com.physiosaathi.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One labelled repetition of the REHAB24-6 dataset. Frames are numbered at 30 per second. */
data class LabelledRep(val person: String, val first: Int, val last: Int, val correct: Boolean)

/** One recording, seen by the app's own pose model from the side the app asks for. */
class Recording(
    val video: String,
    val exercise: ExerciseDefinition,
    val side: Side,
    val frames: List<PoseFrame>,
    val reps: List<LabelledRep>,
    /** Labelled repetitions filmed at an angle the app does not ask for: neither scored nor stray. */
    val otherReps: List<IntRange>,
)

/** What the engine did with one labelled repetition. */
data class RepResult(val rep: LabelledRep, val counted: Int, val warnings: Set<String>)

/** [strayReps]: repetitions counted where the physiotherapist labelled none. */
class RecordingResult(val recording: Recording, val reps: List<RepResult>, val strayReps: Int)

/**
 * Reads the REHAB24-6 dataset (https://zenodo.org/records/13305826) from a folder outside this
 * repository. Its licence is non-commercial, so no recording or label may be committed here.
 */
object Rehab246 {
    /** The model output keeps every second video frame: 15 a second. */
    private const val FRAME_STEP = 2

    /** Smoothing and confirming make the engine report a rep a little after it ends. */
    private const val REPORT_DELAY_FRAMES = 12

    private val EXERCISES = mapOf(
        "1" to Exercises.SHOULDER_ABDUCTION,
        "2" to Exercises.WALL_ARM_SLIDES,
        "3" to Exercises.WALL_PUSH_UP,
        "4" to Exercises.HIP_ABDUCTION,
        "5" to Exercises.MINI_LUNGE,
        "6" to Exercises.MINI_SQUAT,
    )

    fun load(dir: File): List<Recording> {
        val labels = File(dir, "Segmentation.csv").readLines().drop(1).map { it.split(';') }
        return labels.filter { it[6] != "half-profile" }
            .groupBy { row -> Triple(row[0], row[6], row[8]) }
            .mapNotNull { (key, rows) ->
                val (video, orientation, subtype) = key
                val exercise = EXERCISES.getValue(rows[0][2])
                val camera = if ((orientation == "front") == (exercise.cameraView == CameraView.FRONT)) 17 else 18
                val file = File(dir, "mp").listFiles().orEmpty().firstOrNull { it.name.startsWith("$video-Camera$camera-") }
                    ?: return@mapNotNull null
                val reps = rows.map { LabelledRep(it[3], it[4].toInt(), it[5].toInt(), it[12] == "1") }
                val side = when {
                    !exercise.oneSided -> Side.EITHER
                    "left" in subtype -> Side.LEFT
                    else -> Side.RIGHT
                }
                val from = reps.minOf { it.first } / FRAME_STEP
                val to = (reps.maxOf { it.last } + REPORT_DELAY_FRAMES) / FRAME_STEP
                val start = from * FRAME_STEP
                Recording(
                    video, exercise, side,
                    frames = poses(file).let { it.subList(minOf(from, it.size), minOf(to + 1, it.size)) },
                    reps = reps.map { it.copy(first = it.first - start, last = it.last - start) },
                    otherReps = labels.filter { it[0] == video && it !in rows }
                        .map { it[4].toInt() - start..it[5].toInt() - start },
                )
            }
    }

    fun run(recording: Recording, definition: ExerciseDefinition = recording.exercise): RecordingResult {
        val engine = ExerciseEngine(definition, recording.side)
        var before = emptyMap<String, Int>()
        val done = mutableListOf<Pair<Int, Set<String>>>()
        recording.frames.forEachIndexed { i, frame ->
            if (engine.process(frame).repJustCompleted) {
                val now = engine.summary().warningCounts
                done += i * FRAME_STEP to now.filter { (id, n) -> n > (before[id] ?: 0) }.keys
                before = now
            }
        }
        val reps = recording.reps.map { rep ->
            val mine = done.filter { it.first - REPORT_DELAY_FRAMES in rep.first..rep.last }
            RepResult(rep, mine.size, mine.flatMap { it.second }.toSet())
        }
        val labelled = recording.reps.map { it.first..it.last } + recording.otherReps
        return RecordingResult(recording, reps, done.count { (at, _) -> labelled.none { at - REPORT_DELAY_FRAMES in it } })
    }

    /** A NumPy file of frames x 33 landmarks x (x pixels, y pixels, visibility), as 64-bit floats. */
    private fun poses(file: File): List<PoseFrame> {
        val bytes = file.readBytes()
        val start = 10 + ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getShort(8)
        val header = String(bytes, 10, start - 10)
        check("'<f8'" in header && "'fortran_order': False" in header && ", ${PoseIndex.COUNT}, 3)" in header) { "$file: $header" }
        val values = ByteBuffer.wrap(bytes, start, bytes.size - start).slice().order(ByteOrder.LITTLE_ENDIAN).asDoubleBuffer()
        return List(values.capacity() / (PoseIndex.COUNT * 3)) { f ->
            val landmarks = List(PoseIndex.COUNT) { l ->
                val at = (f * PoseIndex.COUNT + l) * 3
                Landmark(values[at].toFloat(), values[at + 1].toFloat(), values[at + 2].toFloat())
            }
            // The points are already in pixels, so the picture size must not scale them again.
            PoseFrame(landmarks, imageWidth = 1, imageHeight = 1, timestampMs = f * 1000L * FRAME_STEP / 30)
        }
    }
}
