package com.fernando.centraldomotorista.data.local

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.fernando.centraldomotorista.data.local.entity.NotifiedEventEntity
import com.fernando.centraldomotorista.notification.ReminderScheduler
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CostCenterDatabaseMigration3To4Test {

    @Test
    fun `migracao 3 para 4 cria tabela notified_events e scheduler agenda trabalho unico`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CostCenterDatabase::class.java)
            .addMigrations(
                CostCenterDatabase.MIGRATION_1_2,
                CostCenterDatabase.MIGRATION_2_3,
                CostCenterDatabase.MIGRATION_3_4
            )
            .allowMainThreadQueries()
            .build()

        try {
            val now = Instant.parse("2026-11-10T08:00:00Z")
            db.notifiedEventDao().insertAll(
                listOf(NotifiedEventEntity("c1|2026-11|FECHAMENTO", now))
            )
            val keys = db.notifiedEventDao().getAllKeys()
            assertEquals(listOf("c1|2026-11|FECHAMENTO"), keys)
        } finally {
            db.close()
        }

        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val wm = WorkManager.getInstance(context)
        val scheduler = ReminderScheduler(wm)
        scheduler.scheduleDailyReminders(LocalDateTime.of(2026, 11, 10, 7, 0))
        scheduler.scheduleDailyReminders(LocalDateTime.of(2026, 11, 10, 7, 5))

        val infos = wm.getWorkInfosForUniqueWork(ReminderScheduler.WORK_NAME).get()
        assertEquals(1, infos.size)
        assertTrue(infos.isNotEmpty())
    }
}
