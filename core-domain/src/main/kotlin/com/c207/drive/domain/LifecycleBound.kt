package com.c207.drive.domain

interface LifecycleBound {
    fun start() {}
    fun stop() {}
    fun release() {}
}
