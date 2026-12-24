package com.c207.drive.infra.concurrency

interface UiScheduler : LifecycleBound {
    fun post(action: Runnable)
    fun postDelayed(action: Runnable, delayMs: Long): Runnable
    fun remove(action: Runnable)
    override fun release() // removes all pending callbacks/messages owned by this scheduler
}
