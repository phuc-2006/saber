package com.saber.android.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE ASC")
    fun observeAllFolders(): Flow<List<FolderEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: FolderEntity)

    @Query("UPDATE folders SET name = :name, colorName = :colorName, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateMeta(id: String, name: String, colorName: String, updatedAt: Long)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name COLLATE NOCASE ASC")
    fun observeAllTags(): Flow<List<TagEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(tag: TagEntity)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun deleteById(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun attachTag(ref: NoteTagCrossRef)

    @Query("DELETE FROM note_tags WHERE note_id = :noteId AND tag_id = :tagId")
    suspend fun detachTag(noteId: String, tagId: String)

    @Query("SELECT * FROM note_tags")
    fun observeAllCrossRefs(): Flow<List<NoteTagCrossRef>>
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes WHERE is_trashed = 0 ORDER BY updated_at DESC")
    fun observeActiveNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE is_trashed = 1 ORDER BY trashed_at DESC")
    fun observeTrashedNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): NoteEntity?

    @Query("SELECT COUNT(*) FROM notes")
    suspend fun countAll(): Int

    @Query(
        """
        SELECT notes.* FROM notes
        JOIN notes_fts ON notes.rowid = notes_fts.rowid
        WHERE notes.is_trashed = 0 AND notes_fts MATCH :ftsQuery
        ORDER BY notes.updated_at DESC
        """,
    )
    fun searchNotesFts(ftsQuery: String): Flow<List<NoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)

    @Query("UPDATE notes SET title = :title, updated_at = :updatedAt WHERE id = :id")
    suspend fun rename(id: String, title: String, updatedAt: Long)

    @Query("UPDATE notes SET folder_id = :folderId, updated_at = :updatedAt WHERE id = :id")
    suspend fun moveToFolder(id: String, folderId: String?, updatedAt: Long)

    @Query("UPDATE notes SET is_favorite = :favorite WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean)

    @Query("UPDATE notes SET is_trashed = 1, trashed_at = :now WHERE id = :id")
    suspend fun moveToTrash(id: String, now: Long)

    @Query("UPDATE notes SET is_trashed = 0, trashed_at = NULL WHERE id = :id")
    suspend fun restoreFromTrash(id: String)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deletePermanently(id: String)

    @Query("DELETE FROM notes WHERE is_trashed = 1")
    suspend fun emptyTrash()

    @Query(
        """
        UPDATE notes SET
            page_count = :pageCount,
            searchable_text = :searchableText,
            thumbnail_path = :thumbnailPath,
            updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun updateContentMetadata(
        id: String,
        pageCount: Int,
        searchableText: String,
        thumbnailPath: String?,
        updatedAt: Long,
    )
}
