package com.example.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.model.AcademicCandidate
import com.example.model.AcademicProviderId
import com.example.model.CandidateState
import com.example.model.RelevanceFactor
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

@Entity(
    tableName = "academic_candidates",
    foreignKeys = [
        ForeignKey(
            entity = ResearchEntity::class,
            parentColumns = ["id"],
            childColumns = ["research_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["research_id"]),
        Index(value = ["research_id", "doi_normalized"]),
        Index(value = ["research_id", "canonical_url"])
    ]
)
data class AcademicCandidateEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "research_id")
    val researchId: String,
    @ColumnInfo(name = "providers_json")
    val providersJson: String,
    @ColumnInfo(name = "query_origin")
    val queryOrigin: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "authors_json")
    val authorsJson: String,
    @ColumnInfo(name = "publication_year")
    val publicationYear: Int?,
    @ColumnInfo(name = "venue_or_journal")
    val venueOrJournal: String?,
    @ColumnInfo(name = "doi_raw")
    val doiRaw: String?,
    @ColumnInfo(name = "doi_normalized")
    val doiNormalized: String?,
    @ColumnInfo(name = "candidate_url")
    val candidateUrl: String?,
    @ColumnInfo(name = "canonical_url")
    val canonicalUrl: String?,
    @ColumnInfo(name = "abstract_snippet")
    val abstractSnippet: String?,
    @ColumnInfo(name = "relevance_score")
    val relevanceScore: Double,
    @ColumnInfo(name = "relevance_factors_json")
    val relevanceFactorsJson: String,
    @ColumnInfo(name = "candidate_state")
    val candidateState: String,
    @ColumnInfo(name = "possible_duplicate_of")
    val possibleDuplicateOf: String?,
    @ColumnInfo(name = "promoted_source_id")
    val promotedSourceId: String?,
    @ColumnInfo(name = "discovered_at")
    val discoveredAt: Long
)

private object CandidateJsonCodec {
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val stringListAdapter = moshi.adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )
    private val factorListAdapter = moshi.adapter<List<RelevanceFactor>>(
        Types.newParameterizedType(List::class.java, RelevanceFactor::class.java)
    )

    fun encodeStrings(items: List<String>): String = stringListAdapter.toJson(items)
    fun decodeStrings(json: String?): List<String> =
        if (json.isNullOrBlank()) emptyList() else runCatching { stringListAdapter.fromJson(json) }.getOrNull().orEmpty()

    fun encodeFactors(items: List<RelevanceFactor>): String = factorListAdapter.toJson(items)
    fun decodeFactors(json: String?): List<RelevanceFactor> =
        if (json.isNullOrBlank()) emptyList() else runCatching { factorListAdapter.fromJson(json) }.getOrNull().orEmpty()
}

fun AcademicCandidate.toEntity(): AcademicCandidateEntity = AcademicCandidateEntity(
    id = id,
    researchId = researchId,
    providersJson = CandidateJsonCodec.encodeStrings(providers.map { it.name }),
    queryOrigin = queryOrigin,
    title = title,
    authorsJson = CandidateJsonCodec.encodeStrings(authors),
    publicationYear = publicationYear,
    venueOrJournal = venueOrJournal,
    doiRaw = doiRaw,
    doiNormalized = doiNormalized,
    candidateUrl = candidateUrl,
    canonicalUrl = canonicalUrl,
    abstractSnippet = abstractSnippet,
    relevanceScore = relevanceScore,
    relevanceFactorsJson = CandidateJsonCodec.encodeFactors(relevanceFactors),
    candidateState = state.name,
    possibleDuplicateOf = possibleDuplicateOf,
    promotedSourceId = promotedSourceId,
    discoveredAt = discoveredAt
)

fun AcademicCandidateEntity.toDomain(): AcademicCandidate = AcademicCandidate(
    id = id,
    researchId = researchId,
    providers = CandidateJsonCodec.decodeStrings(providersJson).mapNotNull { AcademicProviderId.fromName(it) },
    queryOrigin = queryOrigin,
    title = title,
    authors = CandidateJsonCodec.decodeStrings(authorsJson),
    publicationYear = publicationYear,
    venueOrJournal = venueOrJournal,
    doiRaw = doiRaw,
    doiNormalized = doiNormalized,
    candidateUrl = candidateUrl,
    canonicalUrl = canonicalUrl,
    abstractSnippet = abstractSnippet,
    relevanceScore = relevanceScore,
    relevanceFactors = CandidateJsonCodec.decodeFactors(relevanceFactorsJson),
    state = CandidateState.fromName(candidateState),
    possibleDuplicateOf = possibleDuplicateOf,
    promotedSourceId = promotedSourceId,
    discoveredAt = discoveredAt
)
