package com.irminsul.codex.data.project

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface ProjectDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertProject(project: ProjectRecord)

    @Update
    suspend fun updateProject(project: ProjectRecord): Int

    @Query("SELECT * FROM projects WHERE id = :id")
    suspend fun getProject(id: String): ProjectRecord?

    @Query("SELECT * FROM projects ORDER BY updatedAtEpochMillis DESC, id ASC LIMIT :limit")
    suspend fun recentProjects(limit: Int): List<ProjectRecord>

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteProject(id: String): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTask(task: ProjectTaskRecord)

    @Update
    suspend fun updateTask(task: ProjectTaskRecord): Int

    @Query("SELECT * FROM project_tasks WHERE id = :id")
    suspend fun getTask(id: String): ProjectTaskRecord?

    @Query("""
        SELECT * FROM project_tasks
        WHERE projectId = :projectId
        ORDER BY updatedAtEpochMillis DESC, id ASC
        LIMIT :limit
    """)
    suspend fun tasksForProject(projectId: String, limit: Int): List<ProjectTaskRecord>

    @Query("DELETE FROM project_tasks WHERE id = :id")
    suspend fun deleteTask(id: String): Int
}
