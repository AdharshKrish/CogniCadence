package com.example

import com.example.audio.KokoroPhonemizer
import com.example.data.ingestion.BlockKind
import com.example.data.ingestion.DocumentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun documentParserSegmentsHeadingsParagraphsCodeBlocksAndTapOffsets() {
        val sample = """
            # Zero Trust Lab

            Kerberos protects Active Directory credentials. Tapping any word seeks instantly.

            ```bash
            klist tickets
            ```
        """.trimIndent()

        val parsed = DocumentParser.parse(1L, "Test", sample)
        assertEquals(3, parsed.blocks.size)
        assertEquals(BlockKind.HEADING_1, parsed.blocks[0].kind)
        assertEquals(BlockKind.PARAGRAPH, parsed.blocks[1].kind)
        assertEquals(BlockKind.CODE_BLOCK, parsed.blocks[2].kind)
        assertTrue(parsed.sentences.size >= 4)

        val tapTarget = parsed.findSentenceForBlockOffset(1, 52)
        assertNotNull(tapTarget)
        assertEquals(2, tapTarget!!.first)
    }

    @Test
    fun kokoroPhonemizerUsesAuthenticMisakiDiphthongsAndStress() {
        val ipa = KokoroPhonemizer.textToIpa("Make time to go out and enjoy real voice audio.")
        // Must use Misaki uppercase diphthongs A/I/O/W/Y and never eSpeak's iː/eɪ/oʊ
        assertTrue("Expected Misaki A for 'make': $ipa", ipa.contains("A"))
        assertTrue("Expected Misaki I for 'time': $ipa", ipa.contains("I"))
        assertTrue("Expected Misaki O for 'go': $ipa", ipa.contains("O"))
        assertTrue("Expected Misaki W for 'out': $ipa", ipa.contains("W"))
        assertTrue("Expected Misaki Y for 'voice': $ipa", ipa.contains("Y"))
        assertTrue("Expected primary stress markers: $ipa", ipa.contains("ˈ"))
        assertFalse("Must not emit eSpeak lengthening ː in US Misaki: $ipa", ipa.contains("ː"))

        val ids = KokoroPhonemizer.textToTokenIds("Kerberos and AI quantization in 2026.")
        assertTrue(ids.size > 15)
        assertEquals(0L, ids.first())
        assertEquals(0L, ids.last())
    }

    @Test
    fun kokoroPhonemizerParsesMisakiJsonStringAndPosDefaultEntries() {
        val sampleJson = """
            {
              "ephemeral": "ɪfˈɛmɚəl",
              "read": {
                "DEFAULT": "ɹˈid",
                "VBD": "ɹˈɛd"
              }
            }
        """.trimIndent()
        val count = KokoroPhonemizer.loadMisakiJsonString(sampleJson)
        assertEquals(2, count)
        assertEquals("ɪfˈɛmɚəl", KokoroPhonemizer.textToIpa("ephemeral"))
        assertEquals("ɹˈid", KokoroPhonemizer.textToIpa("read"))
    }
}
