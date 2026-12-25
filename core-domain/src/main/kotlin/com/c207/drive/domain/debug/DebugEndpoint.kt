package com.c207.drive.domain.debug

interface DebugEndpoint : com.c207.drive.domain.LifecycleBound {
    fun isRunning(): Boolean
}