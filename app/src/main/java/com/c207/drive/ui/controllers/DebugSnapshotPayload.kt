package com.c207.drive.ui.controllers

data class DebugSnapshotPayload(
    val ts: Long,
    val speed: Float?,
    val rpm: Float?,
    val gear: String?,
    val coolant: Float?,
    val oil: Float?,
    val fuel: Float?,
    val outside: Float?,
    val battery: Float?,
)
