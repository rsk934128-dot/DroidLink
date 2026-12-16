package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.CallRecordingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CallRecordingDao {
    @Query("SELECT * FROM call_recordings ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<CallRecordingEntity>>

    @Query("SELECT * FROM call_recordings WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): CallRecordingEntity?

    @Query("SELECT * FROM call_recordings WHERE syncStatus IN ('PENDING', 'FAILED', 'UPLOADING') ORDER BY createdAt ASC")
    suspend fun getPendingOrFailed(): List<CallRecordingEntity>

    @Query("SELECT * FROM call_recordings WHERE syncStatus = 'RECORDING' ORDER BY createdAt ASC")
    suspend fun getStuckRecordingRows(): List<CallRecordingEntity>

    @Query("SELECT * FROM call_recordings WHERE syncStatus IN ('PENDING', 'FAILED', 'UPLOADING', 'RECORDING') ORDER BY createdAt DESC LIMIT 12")
    suspend fun getUnsyncedQueueSnapshot(): List<CallRecordingEntity>

    @Query("SELECT COUNT(*) FROM call_recordings WHERE syncStatus IN ('PENDING', 'FAILED', 'UPLOADING', 'RECORDING')")
    suspend fun countUnsynced(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: CallRecordingEntity): Long

    @Update
    suspend fun update(entity: CallRecordingEntity)

    @Query("UPDATE call_recordings SET tags = :tags WHERE id = :id")
    suspend fun updateTags(id: Long, tags: String)

    @Query("UPDATE call_recordings SET notes = :notes WHERE id = :id")
    suspend fun updateNotes(id: Long, notes: String)

    @Query("DELETE FROM call_recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}
