package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [TokenEntity::class, DeskEntity::class, ClinicConfigEntity::class],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tokenDao(): TokenDao
    abstract fun deskDao(): DeskDao
    abstract fun clinicConfigDao(): ClinicConfigDao

    companion object {
        private val instances = mutableMapOf<String, AppDatabase>()

        fun getInstance(context: Context, userScopeKey: String = "default"): AppDatabase {
            val safeKey = userScopeKey
                .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                .take(48)
                .ifBlank { "default" }
            val dbName = "clinic_queue_${safeKey}.db"

            return synchronized(this) {
                instances.getOrPut(dbName) {
                    Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        dbName
                    )
                        .fallbackToDestructiveMigration(dropAllTables = true)
                        .build()
                }
            }
        }
    }
}
