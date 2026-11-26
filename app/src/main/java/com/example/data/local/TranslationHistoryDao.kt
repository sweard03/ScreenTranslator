package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TranslationHistoryDao {
    // LIMIT обязателен: без него вся таблица целиком материализуется в StateFlow
    // во ViewModel, а таблица растёт от каждого переведённого блока.
    @Query("SELECT * FROM translation_history ORDER BY timestamp DESC LIMIT 500")
    fun observeAll(): Flow<List<TranslationHistoryEntity>>

    @Query(
        """
        SELECT * FROM translation_history
        WHERE (:onlyFavorites = 0 OR isFavorite = 1)
          AND (:query = '' OR originalText LIKE '%' || :query || '%' COLLATE NOCASE OR translatedText LIKE '%' || :query || '%' COLLATE NOCASE)
        ORDER BY timestamp DESC
        LIMIT 500
        """
    )
    fun observeFiltered(query: String, onlyFavorites: Boolean): Flow<List<TranslationHistoryEntity>>

    @Query(
        """
        SELECT * FROM translation_history
        WHERE (:onlyFavorites = 0 OR isFavorite = 1)
          AND (:query = '' OR originalText LIKE '%' || :query || '%' COLLATE NOCASE OR translatedText LIKE '%' || :query || '%' COLLATE NOCASE)
        ORDER BY timestamp DESC
        LIMIT 500
        """
    )
    suspend fun searchFiltered(query: String, onlyFavorites: Boolean): List<TranslationHistoryEntity>

    @Query("SELECT COUNT(*) FROM translation_history")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT * FROM translation_history WHERE originalText = :original AND sourceLang = :src AND targetLang = :tgt LIMIT 1")
    suspend fun findExisting(original: String, src: String, tgt: String): TranslationHistoryEntity?

    /** Удаляет записи старше отсечки — реализация политики хранения истории. */
    @Query("DELETE FROM translation_history WHERE timestamp < :cutoff AND isFavorite = 0")
    suspend fun deleteOlderThan(cutoff: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: TranslationHistoryEntity): Long

    @Query("UPDATE translation_history SET isFavorite = :favorite WHERE id = :id")
    suspend fun updateFavorite(id: Long, favorite: Boolean)

    @Query("DELETE FROM translation_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM translation_history")
    suspend fun clearAll()
}

