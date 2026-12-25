package com.c207.drive.core.model

/** Reconstructed gearbox drive mode. Cold start is always E; the OEM button cycles E→S→A→M→E. */
enum class DriveMode { E, S, A, M, UNKNOWN }
