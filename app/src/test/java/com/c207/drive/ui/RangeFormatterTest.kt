package com.c207.drive.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RangeFormatterTest {
    @Test
    fun `estimated range gets tilde prefix and exact range does not`() {
        assertEquals("~528 км", RangeFormatter.label(528, true))
        assertEquals("528 км", RangeFormatter.label(528, false))
    }

    @Test
    fun `basis note formats learned consumption with a decimal point`() {
        assertEquals("оценка 12.5 л/100", RangeFormatter.basisNote(12.5f))
        assertNull(RangeFormatter.basisNote(null))
    }
}
