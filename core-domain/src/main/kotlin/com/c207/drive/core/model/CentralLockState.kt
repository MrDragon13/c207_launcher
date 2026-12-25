package com.c207.drive.core.model

/** Latched central-lock state. There is no constant CAN bit; pulses are latched in memory only. */
enum class CentralLockState { LOCKED, UNLOCKED }
