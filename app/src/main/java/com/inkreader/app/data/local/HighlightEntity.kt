package com.inkreader.app.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.inkreader.app.domain.model.Highlight
import com.inkreader.app.domain.model.HighlightColor

@Entity(
    tableName = "highlights",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("bookId")]
)
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val unitIndex: Int,
    val progressInUnit: Float,
    val selectedText: String,
    val note: String,
    val colorName: String,
    val createdAt: Long
) {
    fun toDomain(): Highlight = Highlight(
        id = id,
        bookId = bookId,
        unitIndex = unitIndex,
        progressInUnit = progressInUnit,
        selectedText = selectedText,
        note = note,
        color = HighlightColor.fromName(colorName),
        createdAt = createdAt
    )
}
