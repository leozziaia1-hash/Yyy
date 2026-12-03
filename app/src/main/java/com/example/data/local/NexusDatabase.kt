package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.AppProfileRuleEntity
import com.example.data.model.BatteryTelemetryEntity
import com.example.data.model.ButtonMappingEntity
import com.example.data.model.PeripheralDeviceEntity
import com.example.data.model.PointerPresetEntity

@Database(
    entities = [
        PeripheralDeviceEntity::class,
        BatteryTelemetryEntity::class,
        PointerPresetEntity::class,
        ButtonMappingEntity::class,
        AppProfileRuleEntity::class,
    ],
    version = 2,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class NexusDatabase : RoomDatabase() {
    abstract fun peripheralDao(): PeripheralDao

    companion object {
        @Volatile
        private var instance: NexusDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE button_mappings ADD COLUMN targetAppPackage TEXT")
            }
        }

        fun getInstance(context: Context): NexusDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NexusDatabase::class.java,
                    "nexushid_local.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
