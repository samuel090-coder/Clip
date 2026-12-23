package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ClipForgeDao {
    @Query("SELECT * FROM video_projects ORDER BY createdAtMillis DESC")
    fun observeAllProjects(): Flow<List<VideoProjectEntity>>

    @Query("SELECT * FROM generated_clips ORDER BY createdAtMillis DESC, highlightScore DESC")
    fun observeAllClips(): Flow<List<GeneratedClipEntity>>

    @Query("SELECT * FROM generated_clips WHERE projectId = :projectId ORDER BY startSeconds ASC")
    fun observeClipsForProject(projectId: Long): Flow<List<GeneratedClipEntity>>

    @Query("SELECT * FROM generated_clips WHERE id = :clipId LIMIT 1")
    fun observeClipById(clipId: Long): Flow<GeneratedClipEntity?>

    @Query("SELECT * FROM generated_clips WHERE id = :clipId LIMIT 1")
    suspend fun getClipById(clipId: Long): GeneratedClipEntity?

    @Query("SELECT * FROM video_projects WHERE id = :projectId LIMIT 1")
    suspend fun getProjectById(projectId: Long): VideoProjectEntity?

    @Query("SELECT * FROM generated_clips WHERE projectId = :projectId ORDER BY startSeconds ASC")
    suspend fun getClipsForProject(projectId: Long): List<GeneratedClipEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: VideoProjectEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertClips(clips: List<GeneratedClipEntity>)

    @Update
    suspend fun updateClip(clip: GeneratedClipEntity)

    @Query("UPDATE generated_clips SET isFavorite = :favorite WHERE id = :clipId")
    suspend fun setClipFavorite(clipId: Long, favorite: Boolean)

    @Query("UPDATE generated_clips SET exportedUri = :exportedUri WHERE id = :clipId")
    suspend fun updateClipExportedUri(clipId: Long, exportedUri: String)

    @Query(
        "UPDATE generated_clips SET sourceType = :sourceType, sourceUriOrUrl = :sourceUri, " +
            "projectDurationSeconds = :durationSeconds, thumbnailPath = COALESCE(:thumbnailPath, thumbnailPath) " +
            "WHERE id = :clipId"
    )
    suspend fun attachLocalVideoToClip(
        clipId: Long,
        sourceType: String,
        sourceUri: String,
        durationSeconds: Int,
        thumbnailPath: String?
    )

    @Query("DELETE FROM video_projects WHERE id = :projectId")
    suspend fun deleteProject(projectId: Long)

    @Query("DELETE FROM generated_clips WHERE id = :clipId")
    suspend fun deleteClip(clipId: Long)
}
