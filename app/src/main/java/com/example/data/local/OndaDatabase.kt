package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        GroupEntity::class,
        GroupMemberEntity::class,
        ExpenseEntity::class,
        ExpensePayerEntity::class,
        ExpenseShareEntity::class,
        SettlementEntity::class,
        LedgerOpEntity::class,
        ConflictAuditEntity::class,
        SyncPeerStateEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class OndaDatabase : RoomDatabase() {
    abstract fun ondaDao(): OndaDao

    companion object {
        @Volatile
        private var INSTANCE: OndaDatabase? = null

        /** v2 adds an optional UPI ID to each member for direct `upi://pay` settle-ups. */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE group_members ADD COLUMN upiId TEXT")
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)

        fun getInstance(context: Context): OndaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OndaDatabase::class.java,
                    "onda_ledger_v1.db"
                ).addMigrations(*ALL_MIGRATIONS).build().also { INSTANCE = it }
            }
        }
    }
}
