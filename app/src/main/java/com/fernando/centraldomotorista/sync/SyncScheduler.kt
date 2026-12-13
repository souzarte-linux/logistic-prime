package com.fernando.centraldomotorista.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workManager: WorkManager
) {
    companion object {
        const val ONE_TIME_SYNC_WORK_NAME = "one_time_sync_work"
        const val PERIODIC_SYNC_WORK_NAME = "periodic_sync_work"
        const val PERIODIC_INTERVAL_HOURS = 6L
        const val ONE_TIME_RECONCILER_WORK_NAME = "one_time_settlement_reconciler_work"
        const val PERIODIC_RECONCILER_WORK_NAME = "periodic_settlement_reconciler_work"
        const val PERIODIC_RECONCILER_INTERVAL_HOURS = 1L
        const val ONE_TIME_RESERVE_RECONCILER_WORK_NAME = "one_time_reserve_reconciler_work"
        const val PERIODIC_RESERVE_RECONCILER_WORK_NAME = "periodic_reserve_reconciler_work"
    }

    fun scheduleOneTimeSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniqueWork(
            ONE_TIME_SYNC_WORK_NAME,
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            request
        )
    }

    fun schedulePeriodicSync() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<SyncWorker>(
            PERIODIC_INTERVAL_HOURS, TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_SYNC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scheduleSettlementReconciler() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val oneTime = OneTimeWorkRequestBuilder<SettlementReconcilerWorker>()
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniqueWork(
            ONE_TIME_RECONCILER_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            oneTime
        )

        val periodic = PeriodicWorkRequestBuilder<SettlementReconcilerWorker>(
            PERIODIC_RECONCILER_INTERVAL_HOURS, TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_RECONCILER_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic
        )
    }

    fun scheduleReserveAllocationReconciler() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val oneTime = OneTimeWorkRequestBuilder<ReserveAllocationReconcilerWorker>()
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniqueWork(
            ONE_TIME_RESERVE_RECONCILER_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            oneTime
        )

        val periodic = PeriodicWorkRequestBuilder<ReserveAllocationReconcilerWorker>(
            PERIODIC_RECONCILER_INTERVAL_HOURS, TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_RESERVE_RECONCILER_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic
        )
    }
}
