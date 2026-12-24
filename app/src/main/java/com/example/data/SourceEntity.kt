package com.example.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sources",
    foreignKeys = [
        ForeignKey(
            entity = ResearchEntity::class,
            parentColumns = ["id"],
            childColumns = ["research_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["research_id"])]
)
data class SourceEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "research_id")
    val researchId: String,
    @ColumnInfo(name = "input_type")
    val inputType: String,
    @ColumnInfo(name = "original_url")
    val originalUrl: String,
    @ColumnInfo(name = "final_url")
    val finalUrl: String?,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "consulted_at")
    val consultedAt: Long?,
    @ColumnInfo(name = "http_status_code")
    val httpStatusCode: Int?,
    @ColumnInfo(name = "extracted_content")
    val extractedContent: String,
    @ColumnInfo(name = "extraction_status")
    val extractionStatus: String,
    @ColumnInfo(name = "verification_status")
    val verificationStatus: String,
    @ColumnInfo(name = "error_detail")
    val errorDetail: String?,
    @ColumnInfo(name = "local_attachment_path")
    val localAttachmentPath: String?,
    @ColumnInfo(name = "content_mime_type")
    val contentMimeType: String?,
    @ColumnInfo(name = "extraction_diagnostics_json")
    val extractionDiagnosticsJson: String? = null
)
