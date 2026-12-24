package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ResearchDao {
    @Transaction
    @Query("SELECT * FROM researches ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<ResearchWithSources>>

    @Transaction
    @Query("SELECT * FROM researches WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<ResearchWithSources?>

    @Transaction
    @Query("SELECT * FROM researches WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ResearchWithSources?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertResearch(entity: ResearchEntity)

    @Update
    suspend fun updateResearch(entity: ResearchEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSources(sources: List<SourceEntity>)

    @Query("DELETE FROM sources WHERE research_id = :researchId")
    suspend fun deleteSourcesByResearchId(researchId: String)

    @Query("DELETE FROM researches WHERE id = :id")
    suspend fun deleteResearchById(id: String)

    @Transaction
    suspend fun upsertWithSources(research: ResearchEntity, sources: List<SourceEntity>) {
        insertResearch(research)
        deleteSourcesByResearchId(research.id)
        if (sources.isNotEmpty()) {
            insertSources(sources)
        }
    }

    @Query(
        "UPDATE researches SET status = :status, progress_percent = :progress, " +
            "error_message = :errorMessage, updated_at = :updatedAt WHERE id = :id"
    )
    suspend fun updateTaskState(
        id: String,
        status: String,
        progress: Int,
        errorMessage: String?,
        updatedAt: Long
    )
}
