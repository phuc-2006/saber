package com.saber.android.core.database

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        FolderEntity::class,
        NoteEntity::class,
        NoteFtsEntity::class,
        TagEntity::class,
        NoteTagCrossRef::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class SaberDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun noteDao(): NoteDao
    abstract fun tagDao(): TagDao
}
