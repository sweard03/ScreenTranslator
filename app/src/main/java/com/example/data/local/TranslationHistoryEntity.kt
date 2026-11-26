package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "translation_history",
    indices = [
        // Индексы объявлены в схеме, поэтому MIGRATION_1_2 создаёт ровно их же —
        // иначе Room отверг бы миграцию из-за расхождения со схемой.
        Index(value = ["timestamp"]),
        Index(value = ["originalText", "sourceLang", "targetLang"])
    ]
)
data class TranslationHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val originalText: String,
    val translatedText: String,
    val sourceLang: String,
    val targetLang: String,
    val sourceType: String = "Экран",
    val isFavorite: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)
