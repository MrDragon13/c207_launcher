package com.c207.drive.infra.concurrency

import android.os.Handler
import android.os.Looper

class HandlerUiScheduler(
    private val handler: Handler = Handler(Looper.getMainLooper())
) : UiScheduler {
    private val lock = Any()
    private val tracked = mutableSetOf<Runnable>()
    private val byOriginal = mutableMapOf<Runnable, Runnable>()

    override fun post(action: Runnable) {
        val wrapper = wrap(action)
        handler.post(wrapper)
    }

    override fun postDelayed(action: Runnable, delayMs: Long): Runnable {
        val wrapper = wrap(action)
        handler.postDelayed(wrapper, delayMs)
        return wrapper
    }

    override fun remove(action: Runnable) {
        val wrapper = synchronized(lock) {
            val mapped = byOriginal.remove(action)
            if (mapped != null) {
                tracked.remove(mapped)
                mapped
            } else if (tracked.remove(action)) {
                // action was passed as the wrapper
                val original = byOriginal.entries.firstOrNull { it.value == action }?.key
                if (original != null) {
                    byOriginal.remove(original)
                }
                action
            } else {
                null
            }
        }
        if (wrapper != null) {
            handler.removeCallbacks(wrapper)
        } else {
            handler.removeCallbacks(action)
        }
    }

    override fun release() {
        val snapshot = synchronized(lock) {
            val copy = tracked.toList()
            tracked.clear()
            byOriginal.clear()
            copy
        }
        for (runnable in snapshot) {
            handler.removeCallbacks(runnable)
        }
        handler.removeCallbacksAndMessages(null)
    }

    private fun wrap(action: Runnable): Runnable {
        val wrapper = object : Runnable {
            override fun run() {
                synchronized(lock) {
                    tracked.remove(this)
                    byOriginal.remove(action)
                }
                action.run()
            }
        }
        synchronized(lock) {
            tracked.add(wrapper)
            byOriginal[action] = wrapper
        }
        return wrapper
    }
}
