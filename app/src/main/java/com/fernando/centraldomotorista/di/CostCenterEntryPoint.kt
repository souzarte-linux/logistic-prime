package com.fernando.centraldomotorista.di

import com.fernando.centraldomotorista.data.repository.costcenter.BankAccountRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CardAccountLinkRepository
import com.fernando.centraldomotorista.data.repository.costcenter.CostCenterSnapshotProvider
import com.fernando.centraldomotorista.data.repository.costcenter.ExpenseSettlementCoordinator
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.fernando.centraldomotorista.data.repository.costcenter.MaintenancePaymentSaga
import com.fernando.centraldomotorista.data.repository.costcenter.ReserveAllocationService
import com.fernando.centraldomotorista.data.repository.costcenter.SettlementRepository
import com.fernando.centraldomotorista.data.repository.costcenter.VaultRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CostCenterEntryPoint {
    fun bankAccountRepository(): BankAccountRepository
    fun vaultRepository(): VaultRepository
    fun ledgerRepository(): LedgerRepository
    fun settlementRepository(): SettlementRepository
    fun maintenancePaymentSaga(): MaintenancePaymentSaga
    fun costCenterSnapshotProvider(): CostCenterSnapshotProvider
    fun reserveAllocationService(): ReserveAllocationService
    fun cardAccountLinkRepository(): CardAccountLinkRepository
    fun expenseSettlementCoordinator(): ExpenseSettlementCoordinator
}
