package com.fernando.centraldomotorista.notification

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.local.LocalDatabaseProvider
import com.fernando.centraldomotorista.data.local.entity.NotifiedEventEntity
import com.fernando.centraldomotorista.data.repository.costcenter.CardInvoiceRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@HiltWorker
class CardInvoiceReminderWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val userSession: UserSession,
    private val settingsRepository: CostCenterSettingsRepository,
    private val cardInvoiceRepository: CardInvoiceRepository,
    private val localDatabaseProvider: LocalDatabaseProvider,
    private val invoiceNotifier: InvoiceNotifier
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val userId = userSession.currentUserId()
        if (userId.isNullOrBlank()) {
            return Result.success()
        }

        return try {
            val settings = settingsRepository.get()
            if (settings != null && !settings.reminderEnabled) {
                return Result.success()
            }

            val offsets = settings?.reminderOffsets ?: listOf(3, 0)
            val today = LocalDate.now(ZoneId.systemDefault())
            val invoices = cardInvoiceRepository.loadAllCreditInvoices(today = today)
            if (invoices.isEmpty()) return Result.success()

            val db = localDatabaseProvider.current()
            val dao = db.notifiedEventDao()
            val notifiedKeys = dao.getAllKeys().toSet()

            val events = CardInvoiceReminderPlanner.plan(
                today = today,
                invoices = invoices,
                notifiedKeys = notifiedKeys,
                offsets = offsets
            )

            val delivered = invoiceNotifier.notifyEvents(events)
            val now = Instant.now()
            if (delivered.isNotEmpty()) {
                dao.insertAll(delivered.map { NotifiedEventEntity(eventKey = it.key, notifiedAt = now) })
            }
            dao.deleteOlderThan(now.minus(60, ChronoUnit.DAYS))
            Result.success()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
