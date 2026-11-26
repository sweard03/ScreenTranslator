package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Database(entities = [TranslationHistoryEntity::class], version = 2, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun historyDao(): TranslationHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * DATA-01 Fix: Explicit non-destructive migration baseline so user history and favorites
         * are preserved across schema updates instead of wiping the database via fallbackToDestructiveMigration.
         *
         * ВАЖНО: до правки версия схемы оставалась 1, а MIGRATION_1_2 была зарегистрирована —
         * то есть миграция никогда не запускалась (переход 1→2 просто не существовал),
         * и индекс из README не создавался. Версия схемы поднята до 2, миграция стала рабочей.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_translation_history_timestamp ON translation_history(timestamp)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_translation_history_lookup " +
                        "ON translation_history(originalText, sourceLang, targetLang)"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "screen_translator.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

class HistoryRepository(private val dao: TranslationHistoryDao) {
    companion object {
        /**
         * Политика хранения истории: распознанный текст экрана — это персональные данные,
         * которые не должны копиться в базе бесконечно. Через 90 дней записи удаляются.
         * Избранное пользователем не удаляется никогда.
         */
        const val HISTORY_RETENTION_MS = 90L * 24L * 60L * 60L * 1000L
    }

    val allHistory: Flow<List<TranslationHistoryEntity>> = dao.observeAll()
    val totalCount: Flow<Int> = dao.observeTotalCount()

    fun observeFiltered(query: String, onlyFavorites: Boolean): Flow<List<TranslationHistoryEntity>> {
        return dao.observeFiltered(query.trim(), onlyFavorites)
    }

    suspend fun searchFiltered(query: String, onlyFavorites: Boolean): List<TranslationHistoryEntity> {
        return dao.searchFiltered(query.trim(), onlyFavorites)
    }

    suspend fun recordTranslation(
        original: String,
        translated: String,
        sourceLang: String,
        targetLang: String,
        sourceType: String = "Экран"
    ) {
        val cleanOrig = original.trim()
        val cleanTrans = translated.trim()
        if (cleanOrig.length < 2 || cleanTrans.isEmpty() || cleanOrig.equals(cleanTrans, ignoreCase = true)) {
            return
        }
        val existing = dao.findExisting(cleanOrig, sourceLang, targetLang)
        if (existing != null) {
            dao.insert(
                existing.copy(
                    translatedText = cleanTrans,
                    timestamp = System.currentTimeMillis(),
                    sourceType = sourceType
                )
            )
        } else {
            dao.insert(
                TranslationHistoryEntity(
                    originalText = cleanOrig,
                    translatedText = cleanTrans,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    sourceType = sourceType
                )
            )
        }
        // Политика хранения: подчищаем записи, вышедшие за срок retention.
        runCatching {
            dao.deleteOlderThan(System.currentTimeMillis() - HISTORY_RETENTION_MS)
        }
    }

    suspend fun toggleFavorite(item: TranslationHistoryEntity) {
        dao.updateFavorite(item.id, !item.isFavorite)
    }

    suspend fun deleteItem(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.clearAll()
    }
}

