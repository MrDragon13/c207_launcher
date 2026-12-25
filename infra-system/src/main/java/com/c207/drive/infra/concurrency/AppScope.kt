package com.c207.drive.infra.concurrency

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class AppScope(dispatcher: CoroutineDispatcher) : com.c207.drive.domain.LifecycleBound {
    val coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher)

    override fun release() {
        coroutineScope.cancel()
    }
}
