package com.c207.drive.journal

import com.c207.drive.domain.LifecycleBound

class BoardJournalOwner(
    val service: BoardJournalService
) : LifecycleBound {
    override fun start() = service.start()
    override fun stop() = service.stop()
    override fun release() = service.release()
}
