package com.echoloci.spatial.audio

import com.echoloci.spatial.model.UserSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioPackIndexTest {

    @Test
    fun `hashKey is deterministic and matches Python SHA-256 prefix vectors`() {
        assertEquals(
            8554715405885153168L,
            ElapIndex.hashKey(AudioPackManager.wordKey("  Academic "))
        )
        assertEquals(
            4324628956024993835L,
            ElapIndex.hashKey(AudioPackManager.wordKey("achieve"))
        )
        assertEquals(
            -5936563247295119429L,
            ElapIndex.hashKey(AudioPackManager.exampleKey("  Hello world. "))
        )
        assertEquals(
            -8819325609922299033L,
            ElapIndex.hashKey(AudioPackManager.zhKey(" 学术的；学院的 "))
        )
    }

    @Test
    fun `normalization helpers format keys consistently`() {
        assertEquals("w:persevere", AudioPackManager.wordKey("  Persevere\n"))
        assertEquals("e:Keep going.", AudioPackManager.exampleKey(" Keep going. "))
        assertEquals("z:坚持，不放弃", AudioPackManager.zhKey(" 坚持；不放弃 "))
    }

    @Test
    fun `parse and lookup resolve hits and misses from synthetic ELAP index`() {
        val entries = listOf(
            Triple(AudioPackManager.wordKey("academic"), 64, 1200),
            Triple(AudioPackManager.wordKey("achieve"), 1264, 980),
            Triple(AudioPackManager.exampleKey("Hello world."), 2244, 3456),
        ).map { (key, offset, len) ->
            Triple(ElapIndex.hashKey(key), offset, len)
        }.sortedBy { it.first }

        val buf = ByteBuffer.allocate(16 + entries.size * 16).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('E'.code.toByte())
        buf.put('L'.code.toByte())
        buf.put('A'.code.toByte())
        buf.put('P'.code.toByte())
        buf.putInt(1)
        buf.putInt(entries.size)
        buf.putInt(0)
        for ((hash, offset, len) in entries) {
            buf.putLong(hash)
            buf.putInt(offset)
            buf.putInt(len)
        }

        val index = ElapIndex.parse(buf.array())
        assertNotNull(index)
        assertEquals(3, index!!.size)

        assertEquals(ClipSpan(64L, 1200), index.lookup(AudioPackManager.wordKey("Academic")))
        assertEquals(ClipSpan(1264L, 980), index.lookup(AudioPackManager.wordKey("achieve")))
        assertEquals(ClipSpan(2244L, 3456), index.lookup(AudioPackManager.exampleKey("Hello world.")))
        assertNull(index.lookup(AudioPackManager.wordKey("missing")))
    }

    @Test
    fun `parse rejects invalid magic, unsupported version, and truncated buffers`() {
        val badMagic = ByteArray(16).apply {
            this[0] = 'X'.code.toByte()
            this[1] = 'L'.code.toByte()
            this[2] = 'A'.code.toByte()
            this[3] = 'P'.code.toByte()
        }
        assertNull(ElapIndex.parse(badMagic))

        val badVersion = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("ELAP".toByteArray(Charsets.US_ASCII))
            putInt(99)
            putInt(0)
            putInt(0)
        }.array()
        assertNull(ElapIndex.parse(badVersion))

        val truncated = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("ELAP".toByteArray(Charsets.US_ASCII))
            putInt(1)
            putInt(2)
            putInt(0)
            putInt(0)
        }.array()
        assertNull(ElapIndex.parse(truncated))
    }

    @Test
    fun `resolvePackOrder rotates deterministically for HVPT and preserves fallbacks`() {
        val heart = VoicePackInfo(
            id = "en_us_heart",
            lang = SpeechLang.EN,
            displayName = "Heart",
            accent = "US",
            engine = "kokoro",
            packFile = "en_us_heart.elap",
            codec = "ogg_opus",
            clipCount = 16572,
        )
        val bella = VoicePackInfo(
            id = "en_us_bella",
            lang = SpeechLang.EN,
            displayName = "Bella",
            accent = "US",
            engine = "kokoro",
            packFile = "en_us_bella.elap",
            codec = "ogg_opus",
            clipCount = 16572,
        )
        val packs = listOf(heart, bella)

        assertEquals(
            listOf("en_us_heart", "en_us_bella"),
            AudioPackManager.resolvePackOrder(packs, "en_us_heart", 0).map { it.id },
        )
        assertEquals(
            listOf("en_us_bella", "en_us_heart"),
            AudioPackManager.resolvePackOrder(packs, "en_us_heart", 1).map { it.id },
        )
        assertEquals(
            listOf("en_us_heart", "en_us_bella"),
            AudioPackManager.resolvePackOrder(packs, "en_us_heart", 2).map { it.id },
        )
        // When user selects Bella as primary, offset 0 starts with Bella and offset 1 rotates to Heart.
        assertEquals(
            listOf("en_us_bella", "en_us_heart"),
            AudioPackManager.resolvePackOrder(packs, "en_us_bella", 0).map { it.id },
        )
        assertEquals(
            listOf("en_us_heart", "en_us_bella"),
            AudioPackManager.resolvePackOrder(packs, "en_us_bella", 1).map { it.id },
        )
        // Single-pack edge case stays unchanged regardless of offset.
        assertEquals(
            listOf("en_us_heart"),
            AudioPackManager.resolvePackOrder(listOf(heart), "en_us_heart", 1).map { it.id },
        )
    }

    @Test
    fun `UserSettings enables dual voice alternation by default`() {
        assertTrue(UserSettings().enableDualVoiceAlternation)
    }
}
