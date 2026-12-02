package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.audio.KokoroPhonemizer
import com.example.data.ingestion.BlockKind
import com.example.data.ingestion.DocumentParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Cadence", appName)
    }

    @Test
    fun `document parser segments headings paragraphs code blocks and tap offsets`() {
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
    fun `kokoro phonemizer encodes cybersecurity and ai vocabulary with padding`() {
        val ids = KokoroPhonemizer.textToTokenIds("Kerberos and AI quantization on NPU.")
        assertTrue(ids.size > 10)
        assertEquals(0L, ids.first())
        assertEquals(0L, ids.last())
    }
}
