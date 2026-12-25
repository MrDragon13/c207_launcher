package com.c207.drive.ui.compose.mvi

import org.junit.Assert.assertEquals
import org.junit.Test

class MviReducerTest {
    @Test
    fun reduceState_returnsNewImmutableState() {
        data class S(val count: Int) : UiState
        val next = reduceState(S(0)) { it.copy(count = it.count + 1) }
        assertEquals(1, next.count)
    }
}
