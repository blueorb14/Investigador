package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface AcademicCandidateDao {

    @Query(
        "SELECT * FROM academic_candidates WHERE research_id = :researchId " +
            "ORDER BY relevance_score DESC, discovered_at DESC"
    )
    fun observeByResearchId(researchId: String): Flow<List<AcademicCandidateEntity>>

    @Query(
        "SELECT * FROM academic_candidates WHERE research_id = :researchId " +
            "ORDER BY relevance_score DESC, discovered_at DESC"
    )
    suspend fun getByResearchId(researchId: String): List<AcademicCandidateEntity>

    @Query("SELECT * FROM academic_candidates WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AcademicCandidateEntity?

    @Query("SELECT COUNT(*) FROM academic_candidates WHERE research_id = :researchId")
    suspend fun countByResearchId(researchId: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(candidates: List<AcademicCandidateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSource(source: SourceEntity)

    @Query("UPDATE academic_candidates SET candidate_state = :state WHERE id = :id")
    suspend fun updateState(id: String, state: String)

    @Query(
        "UPDATE academic_candidates SET candidate_state = :state, promoted_source_id = :sourceId " +
            "WHERE id = :id"
    )
    suspend fun markPromoted(id: String, sourceId: String, state: String)

    @Query("DELETE FROM academic_candidates WHERE research_id = :researchId AND candidate_state = 'DISMISSED'")
    suspend fun deleteDismissedByResearchId(researchId: String)

    @Query("DELETE FROM academic_candidates WHERE research_id = :researchId")
    suspend fun deleteByResearchId(researchId: String)

    @Query("UPDATE researches SET updated_at = :updatedAt WHERE id = :researchId")
    suspend fun touchResearchUpdatedAt(researchId: String, updatedAt: Long)

    @Transaction
    suspend fun promoteToSource(
        candidateId: String,
        source: SourceEntity,
        promotedStateName: String,
        updatedAt: Long
    ): Boolean {
        val candidate = getById(candidateId) ?: return false
        if (candidate.promotedSourceId != null) {
            return false
        }
        insertSource(source)
        markPromoted(candidateId, source.id, promotedStateName)
        touchResearchUpdatedAt(candidate.researchId, updatedAt)
        return true
    }

    @Transaction
    suspend fun replaceUnpromotedCandidates(
        researchId: String,
        newCandidates: List<AcademicCandidateEntity>
    ) {
        val existing = getByResearchId(researchId)
        val preservedByDoi = existing
            .filter { it.promotedSourceId != null || it.candidateState == "DISMISSED" }
            .mapNotNull { c -> c.doiNormalized?.let { it to c } }
            .toMap()
        val preservedByUrl = existing
            .filter { it.promotedSourceId != null || it.candidateState == "DISMISSED" }
            .mapNotNull { c -> c.canonicalUrl?.let { it to c } }
            .toMap()

        val filtered = newCandidates.filter { candidate ->
            val doiHit = candidate.doiNormalized?.let { preservedByDoi.containsKey(it) } == true
            val urlHit = candidate.canonicalUrl?.let { preservedByUrl.containsKey(it) } == true
            !doiHit && !urlHit
        }
        deleteUnpromotedByResearchId(researchId)
        if (filtered.isNotEmpty()) {
            upsertAll(filtered)
        }
    }

    @Query(
        "DELETE FROM academic_candidates WHERE research_id = :researchId " +
            "AND promoted_source_id IS NULL AND candidate_state != 'DISMISSED'"
    )
    suspend fun deleteUnpromotedByResearchId(researchId: String)
}
