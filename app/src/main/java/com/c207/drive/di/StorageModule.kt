package com.c207.drive.di

import android.content.Context
import com.c207.drive.journal.BoardJournalOwner
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.journal.JournalRepository
import com.c207.drive.journal.db.BoardJournalDatabase
import com.c207.drive.journal.db.JournalDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

@Module
@InstallIn(SingletonComponent::class)
object StorageModule {
    @Provides
    @Singleton
    fun journalDb(@ApplicationContext context: Context): BoardJournalDatabase =
        BoardJournalDatabase.open(context)

    @Provides
    fun journalDao(db: BoardJournalDatabase): JournalDao = db.journalDao()

    @Provides
    @Singleton
    fun boardJournalService(
        @ApplicationContext context: Context,
        repo: JournalRepository,
        clock: Clock,
        ioDispatcher: CoroutineDispatcher,
    ): BoardJournalService = BoardJournalService(
        context = context,
        repo = repo,
        clock = clock,
        ioDispatcher = ioDispatcher,
        defaultDispatcher = Dispatchers.Default
    )

    @Provides
    @Singleton
    fun boardJournalOwner(service: BoardJournalService): BoardJournalOwner =
        BoardJournalOwner(service)
}
