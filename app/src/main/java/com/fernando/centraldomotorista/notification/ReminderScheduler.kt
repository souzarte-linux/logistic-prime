package com.fernando.centraldomotorista.notification

import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReminderScheduler @Inject constructor(
    private val workManager: WorkManager
) {
    fun scheduleDailyReminders(now: LocalDateTime = LocalDateTime.now()) {
        val nextEightAm = now.toLocalDate().atTime(LocalTime.of(8, 0)).let { todayEight ->
            if (now.isBefore(todayEight)) todayEight else todayEight.plusDays(1)
        }
        val initialDelayMinutes = Duration.between(now, nextEightAm).toMinutes().coerceAtLeast(1L)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<CardInvoiceReminderWorker>(24L, TimeUnit.HOURS)
            .setInitialDelay(initialDelayMinutes, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun cancelReminders() {
        workManager.cancelUniqueWork(WORK_NAME)
    }

    companion object {
        const val WORK_NAME = "card_invoice_reminders"
    }
}
