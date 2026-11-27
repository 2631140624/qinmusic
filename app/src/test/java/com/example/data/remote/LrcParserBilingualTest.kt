package com.example.data.remote

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserBilingualTest {

    @Test
    fun parseBilingualParallel_alignsOffsetAndJitterTimestamps() = runBlocking {
        val original = """
            [offset:100]
            [00:10.00]Hello from the other side
            [00:15.20]I must have called a thousand times
            [00:20.00]To tell you I'm sorry
        """.trimIndent()

        val translation = """
            [00:10.22]来自彼岸的问候
            [00:15.10]我一定打过上千次电话
            [00:20.05]//
        """.trimIndent()

        val parsed = LrcParser.parseBilingualParallel(
            originalRaw = original,
            translationRaw = translation,
            sourceLabel = "LRCLIB 双语同步歌词"
        )

        assertTrue(parsed.isSynced)
        assertTrue(parsed.hasTranslation)
        assertEquals(3, parsed.lines.size)
        assertEquals(10_100L, parsed.lines[0].timeMs)
        assertEquals("Hello from the other side", parsed.lines[0].text)
        assertEquals("来自彼岸的问候", parsed.lines[0].translation)
        assertEquals("我一定打过上千次电话", parsed.lines[1].translation)
        // Placeholder "//" translation should be stripped cleanly
        assertNull(parsed.lines[2].translation)
    }

    @Test
    fun encodeAndParseStructuredBilingualRaw_preservesBothTracks() {
        val orig = "[00:05.00]Lemon\n[00:10.00]夢ならばどれほどよかったでしょう"
        val trans = "[00:05.12]柠檬\n[00:10.18]如果是梦该有多好"

        val encoded = LrcParser.encodeBilingualRaw(orig, trans)
        val parsed = LrcParser.parse(encoded, sourceLabel = "本地已缓存双语歌词")

        assertTrue(parsed.isSynced)
        assertTrue(parsed.hasTranslation)
        assertEquals(2, parsed.lines.size)
        assertEquals("柠檬", parsed.lines[0].translation)
        assertEquals("如果是梦该有多好", parsed.lines[1].translation)
    }

    @Test
    fun parseSingleFile_supportsRollbackDualBlockAndInlineSeparators() {
        val rollbackLrc = """
            [00:05.00]Line one in English
            [00:10.00]Line two in English
            [00:18.00]Line three in English
            [00:25.00]Line four in English
            [00:05.08]第一行中文翻译
            [00:10.05]第二行中文翻译
            [00:18.10]第三行中文翻译
            [00:25.00]第四行中文翻译
        """.trimIndent()

        val parsedRollback = LrcParser.parse(rollbackLrc)
        assertTrue(parsedRollback.hasTranslation)
        assertEquals(4, parsedRollback.lines.size)
        assertEquals("第一行中文翻译", parsedRollback.lines[0].translation)
        assertEquals("第四行中文翻译", parsedRollback.lines[3].translation)

        val inlineLrc = """
            [00:08.00]Never gonna give you up / 永远不会放弃你
            [00:12.00]Same language phrase / still English
        """.trimIndent()

        val parsedInline = LrcParser.parse(inlineLrc)
        assertTrue(parsedInline.hasTranslation)
        assertEquals("Never gonna give you up", parsedInline.lines[0].text)
        assertEquals("永远不会放弃你", parsedInline.lines[0].translation)
        // Same-language slash should NOT be falsely split as translation
        assertEquals("Same language phrase / still English", parsedInline.lines[1].text)
        assertNull(parsedInline.lines[1].translation)
    }

    @Test
    fun parsePlainAlternatingBilingualLines_foldsIntoPairs() {
        val plain = """
            I see trees of green
            我看见翠绿的树林
            Red roses too
            还有盛开的红玫瑰
            I see them bloom
            我看见它们绽放
        """.trimIndent()

        val parsed = LrcParser.parse(plain)
        assertFalse(parsed.isSynced)
        assertTrue(parsed.hasTranslation)
        assertEquals(3, parsed.lines.size)
        assertEquals("I see trees of green", parsed.lines[0].text)
        assertEquals("我看见翠绿的树林", parsed.lines[0].translation)
    }
}
