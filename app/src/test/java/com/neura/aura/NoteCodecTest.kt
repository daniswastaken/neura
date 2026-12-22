package com.neura.aura

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteCodecTest {

    @Test
    fun roundTrip_preservesKindsCheckedAndSpecialChars() {
        val items = listOf(
            NoteItem(1L, "Deep work\tblock", NoteKind.TODO, false),
            NoteItem(2L, "Line1\nLine2 \\ slash", NoteKind.NOT_TODO, true)
        )
        val encoded = NoteCodec.encode(items)
        val decoded = NoteCodec.decode(encoded)
        assertEquals(items, decoded)
    }

    @Test
    fun decode_ignoresMalformedLinesAndBlankInput() {
        assertEquals(emptyList<NoteItem>(), NoteCodec.decode(""))
        val raw = "badline\nnotnum\tTODO\t0\thi\n7\tNOT_TODO\t1\tNo doomscroll\n"
        val decoded = NoteCodec.decode(raw)
        assertEquals(1, decoded.size)
        assertEquals(7L, decoded[0].id)
        assertEquals(NoteKind.NOT_TODO, decoded[0].kind)
        assertEquals(true, decoded[0].checked)
        assertEquals("No doomscroll", decoded[0].text)
    }
}
