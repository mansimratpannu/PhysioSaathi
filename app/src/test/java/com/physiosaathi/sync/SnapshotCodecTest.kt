package com.physiosaathi.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotCodecTest {

    @Test
    fun `small and unicode snapshots round trip`() {
        val json = "{\"name\":\"ਮਾਂ / माँ\",\"pain\":3}"
        assertEquals(json, SnapshotCodec.decode(SnapshotCodec.encode(json)))
        assertEquals("", SnapshotCodec.decode(SnapshotCodec.encode("")))
    }

    @Test
    fun `repetitive history compresses and every chunk fits a firestore document`() {
        val row = "{\"exerciseId\":\"mini_squat\",\"reps\":12,\"painScore\":2},"
        val json = "{\"sessions\":[" + row.repeat(20_000) + "]}"
        val chunks = SnapshotCodec.encode(json)
        assertTrue(chunks.sumOf { it.size } < json.toByteArray(Charsets.UTF_8).size / 10)
        assertTrue(chunks.all { it.size <= SnapshotCodec.CHUNK_BYTES })
        assertEquals(json, SnapshotCodec.decode(chunks))
    }

    @Test
    fun `incompressible history is split in order`() {
        // Deterministic pseudo-random text: gzip cannot shrink it much, so the
        // chunking itself is what is being exercised.
        var state = 123456789
        val json = buildString {
            repeat(1_600_000) {
                state = state * 1103515245 + 12345
                append('a' + ((state ushr 16) and 0x7fff) % 26)
            }
        }
        val chunks = SnapshotCodec.encode(json)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.size <= SnapshotCodec.CHUNK_BYTES })
        assertEquals(json, SnapshotCodec.decode(chunks))
    }

    @Test
    fun `corrupt or truncated chunks are not a backup`() {
        assertNull(SnapshotCodec.decode(emptyList()))
        assertNull(SnapshotCodec.decode(listOf(byteArrayOf(1, 2, 3))))
        val chunks = SnapshotCodec.encode("{\"sessions\":[]}")
        assertNull(SnapshotCodec.decode(chunks.map { it.copyOf(it.size - 2) }))
    }
}
