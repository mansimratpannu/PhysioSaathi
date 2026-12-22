package com.physiosaathi.sync

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * How a backup snapshot is stored in Firestore.
 *
 * A snapshot is one JSON document that only grows: a year of typical use is about
 * 800 KB of JSON, and a Firestore document may hold at most 1 MiB. Gzipped, that
 * year is under 90 KB -- the rows repeat the same keys thousands of times, which
 * is exactly what gzip is good at. So the snapshot is gzipped and stored as Blob
 * chunks under the backup document, each chunk comfortably inside the document
 * limit, however many years the history eventually holds.
 *
 * Pure bytes in, bytes out, so it can be tested without Android or Firebase.
 */
object SnapshotCodec {

    /** Bytes per chunk document. Well under Firestore's 1 MiB document cap. */
    const val CHUNK_BYTES = 700_000

    /** The encoding name stored beside the chunks, so a future format can differ. */
    const val ENCODING = "gzip-chunks-v1"

    fun encode(snapshotJson: String): List<ByteArray> {
        val compressed = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(snapshotJson.toByteArray(Charsets.UTF_8)) }
        }.toByteArray()
        if (compressed.isEmpty()) return listOf(compressed)
        return (0 until compressed.size step CHUNK_BYTES).map { from ->
            compressed.copyOfRange(from, minOf(from + CHUNK_BYTES, compressed.size))
        }
    }

    /** The snapshot JSON again, or null if the chunks are not a readable backup. */
    fun decode(chunks: List<ByteArray>): String? = try {
        val joined = ByteArrayOutputStream().also { out ->
            chunks.forEach { out.write(it) }
        }.toByteArray()
        GZIPInputStream(ByteArrayInputStream(joined)).use { it.readBytes() }
            .toString(Charsets.UTF_8)
    } catch (e: Exception) {
        null
    }
}
