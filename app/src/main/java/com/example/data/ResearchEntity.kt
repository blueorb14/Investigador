package com.example.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "researches")
data class ResearchEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "query_description")
    val queryDescription: String,
    @ColumnInfo(name = "expected_results")
    val expectedResults: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "progress_percent")
    val progressPercent: Int,
    @ColumnInfo(name = "summary")
    val summary: String,
    @ColumnInfo(name = "development")
    val development: String,
    @ColumnInfo(name = "supplementary_material")
    val supplementaryMaterial: String,
    @ColumnInfo(name = "provisional_synthesis")
    val provisionalSynthesis: String,
    @ColumnInfo(name = "error_message")
    val errorMessage: String?,
    @ColumnInfo(name = "imported_from")
    val importedFrom: String?
)
