package com.c207.drive.ui.compose.mvi

interface UiState
interface UiIntent
interface UiEffect

inline fun <S : UiState> reduceState(state: S, reducer: (S) -> S): S = reducer(state)
