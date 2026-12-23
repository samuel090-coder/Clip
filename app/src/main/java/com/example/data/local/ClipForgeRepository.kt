package com.example.data.local

import kotlinx.coroutines.flow.Flow

class ClipForgeRepository(private val dao: ClipForgeDao) {
    val allProjects: Flow<List<VideoProjectEntity>> = dao.observeAllProjects()
    val allClips: Flow<List<GeneratedClipEntity>> = dao.observeAllClips()

    fun observeClip(clipId: Long): Flow<GeneratedClipEntity?> = dao.observeClipById(clipId)

    fun observeClipsForProject(projectId: Long): Flow<List<GeneratedClipEntity>> =
        dao.observeClipsForProject(projectId)

    suspend fun getClip(clipId: Long): GeneratedClipEntity? = dao.getClipById(clipId)

    suspend fun getProject(projectId: Long): VideoProjectEntity? = dao.getProjectById(projectId)

    suspend fun getClipsForProject(projectId: Long): List<GeneratedClipEntity> =
        dao.getClipsForProject(projectId)

    suspend fun insertClips(clips: List<GeneratedClipEntity>) = dao.insertClips(clips)

    suspend fun saveProjectWithClips(
        project: VideoProjectEntity,
        clipsBuilder: (projectId: Long) -> List<GeneratedClipEntity>
    ): Long {
        val projectId = dao.insertProject(project)
        val clips = clipsBuilder(projectId)
        dao.insertClips(clips)
        return projectId
    }

    suspend fun updateClip(clip: GeneratedClipEntity) = dao.updateClip(clip)

    suspend fun setFavorite(clipId: Long, favorite: Boolean) = dao.setClipFavorite(clipId, favorite)

    suspend fun markExported(clipId: Long, exportedUri: String) =
        dao.updateClipExportedUri(clipId, exportedUri)

    suspend fun attachLocalVideoToClip(
        clipId: Long,
        sourceUri: String,
        durationSeconds: Int,
        thumbnailPath: String?
    ) = dao.attachLocalVideoToClip(
        clipId = clipId,
        sourceType = VideoSourceType.LOCAL.name,
        sourceUri = sourceUri,
        durationSeconds = durationSeconds,
        thumbnailPath = thumbnailPath
    )

    suspend fun deleteProject(projectId: Long) = dao.deleteProject(projectId)

    suspend fun deleteClip(clipId: Long) = dao.deleteClip(clipId)
}
