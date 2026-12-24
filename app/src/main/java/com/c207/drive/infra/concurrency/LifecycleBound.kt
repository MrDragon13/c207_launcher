package com.c207.drive.infra.concurrency

interface LifecycleBound {
    fun start() {}
    fun stop() {}
    fun release() {}
}
