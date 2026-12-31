package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [DocumentEntity::class, PrinterEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(OfficeTypeConverters::class)
abstract class OfficeDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun printerDao(): PrinterDao

    companion object {
        @Volatile
        private var INSTANCE: OfficeDatabase? = null

        fun getInstance(context: Context): OfficeDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OfficeDatabase::class.java,
                    "office_offline.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
