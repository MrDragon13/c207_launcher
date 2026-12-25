package com.c207.drive.di

import android.content.Context
import com.c207.drive.journal.db.BoardJournalDatabase
import com.c207.drive.journal.db.JournalDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object StorageModule {
    @Provides
    @Singleton
    fun journalDb(@ApplicationContext context: Context): BoardJournalDatabase =
        BoardJournalDatabase.open(context)

    @Provides
    fun journalDao(db: BoardJournalDatabase): JournalDao = db.journalDao()
}
