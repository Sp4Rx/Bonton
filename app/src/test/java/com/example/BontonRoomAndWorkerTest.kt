package com.example

import android.content.Context
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.data.local.OndaDatabase
import com.example.data.share.QrMatrixEncoder
import com.example.data.sync.cloud.BackgroundBackupScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BontonRoomAndWorkerTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun appNameIsBonton() {
        assertEquals("Bonton", context.getString(R.string.app_name))
    }

    @Test
    fun migration1to2AddsUpiIdAndKeepsExistingMembers() {
        val name = "migration-test.db"
        context.deleteDatabase(name)
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        // group_members exactly as Room created it in schema v1
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS `group_members` (`id` TEXT NOT NULL, `groupId` TEXT NOT NULL, " +
                                "`displayName` TEXT NOT NULL, `avatarColorIndex` INTEGER NOT NULL, `deviceNodeId` TEXT, " +
                                "`role` TEXT NOT NULL, `isArchived` INTEGER NOT NULL, `updatedAtHlc` TEXT NOT NULL, PRIMARY KEY(`id`))"
                        )
                        db.execSQL(
                            "INSERT INTO group_members VALUES ('m1','g1','Asha',0,'nd_1','TREASURER',0,'000000000001000:0000:nd_1')"
                        )
                    }

                    override fun onUpgrade(db: androidx.sqlite.db.SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val db = helper.writableDatabase
        OndaDatabase.MIGRATION_1_2.migrate(db)
        db.query("SELECT displayName, upiId FROM group_members WHERE id = 'm1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("Asha", c.getString(0))
            assertTrue(c.isNull(1))
        }
        db.execSQL("UPDATE group_members SET upiId = 'asha@okaxis' WHERE id = 'm1'")
        db.query("PRAGMA table_info(group_members)").use { c ->
            var found = false
            while (c.moveToNext()) {
                if (c.getString(c.getColumnIndexOrThrow("name")) == "upiId") {
                    found = true
                    assertEquals("TEXT", c.getString(c.getColumnIndexOrThrow("type")))
                    assertEquals(0, c.getInt(c.getColumnIndexOrThrow("notnull")))
                }
            }
            assertTrue(found)
        }
        helper.close()
        context.deleteDatabase(name)
    }

    @Test
    fun backgroundBackupIsScheduledAndCancelled() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val wm = WorkManager.getInstance(context)

        BackgroundBackupScheduler.apply(context, enabled = true)
        val scheduled = wm.getWorkInfosForUniqueWork(BackgroundBackupScheduler.UNIQUE_WORK_NAME).get()
        assertEquals(1, scheduled.size)
        assertEquals(WorkInfo.State.ENQUEUED, scheduled.first().state)

        BackgroundBackupScheduler.apply(context, enabled = false)
        val cancelled = wm.getWorkInfosForUniqueWork(BackgroundBackupScheduler.UNIQUE_WORK_NAME).get()
        assertTrue(cancelled.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun backupConstraintsRequireNetworkAndHealthyBattery() {
        val c = BackgroundBackupScheduler.buildConstraints()
        assertEquals(androidx.work.NetworkType.CONNECTED, c.requiredNetworkType)
        assertTrue(c.requiresBatteryNotLow())
    }

    @Test
    fun qrEncoderProducesSquareMatrixAndRejectsHugeCodes() {
        val matrix = QrMatrixEncoder.encode("BONTON:" + "A".repeat(500))
        assertNotNull(matrix)
        assertEquals(matrix!!.size, matrix[0].size)
        assertTrue(matrix.any { row -> row.any { it } })
        assertNull(QrMatrixEncoder.encode("BONTON:" + "A".repeat(4000)))
        assertFalse(QrMatrixEncoder.fits("x".repeat(QrMatrixEncoder.MAX_QR_BYTES + 1)))
    }
}
