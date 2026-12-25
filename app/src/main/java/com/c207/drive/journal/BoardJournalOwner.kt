package com.c207.drive.journal

import com.c207.drive.infra.concurrency.LifecycleBound
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BoardJournalOwner @Inject constructor(
    val service: BoardJournalService
) : LifecycleBound {
    override fun start() = service.start()
    override fun stop() = service.stop()
    override fun release() = service.release()
}
