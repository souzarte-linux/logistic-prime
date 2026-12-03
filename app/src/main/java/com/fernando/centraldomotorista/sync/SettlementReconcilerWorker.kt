package com.fernando.centraldomotorista.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.fernando.centraldomotorista.auth.UserSession
import com.fernando.centraldomotorista.data.remote.api.ExpenseApi
import com.fernando.centraldomotorista.data.repository.costcenter.MaintenancePaymentSaga
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

@HiltWorker
class SettlementReconcilerWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val userSession: UserSession,
    private val saga: MaintenancePaymentSaga,
    private val expenseApi: ExpenseApi
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val userId = userSession.currentUserId()
        if (userId.isNullOrBlank()) {
            return Result.success()
        }

        return try {
            val result = saga.reconcilePending(expenseApi)
            if (result.networkErrors > 0 && runAttemptCount < 3) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
