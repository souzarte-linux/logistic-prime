package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.R
import com.fernando.centraldomotorista.data.model.AccountType
import com.fernando.centraldomotorista.data.model.LedgerEntryType
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.fernando.centraldomotorista.ui.screens.costcenter.SyncChipStatus
import com.fernando.centraldomotorista.ui.screens.costcenter.archiveAccountActiveVaultsWarning
import com.fernando.centraldomotorista.ui.screens.costcenter.labelRes
import com.fernando.centraldomotorista.ui.screens.costcenter.labelText
import com.fernando.centraldomotorista.ui.screens.costcenter.resolve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CostCenterLabelsTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `rotulos de AccountType vem de strings e batem com o label do enum`() {
        AccountType.entries.forEach { type ->
            assertEquals(type.label, context.getString(type.labelRes()))
        }
    }

    @Test
    fun `rotulos de VaultPurpose vem de strings e batem com o label do enum`() {
        VaultPurpose.entries.forEach { purpose ->
            assertEquals(purpose.label, context.getString(purpose.labelRes()))
        }
    }

    @Test
    fun `rotulos de LedgerEntryType vem de strings e batem com o label do enum`() {
        LedgerEntryType.entries.forEach { entryType ->
            assertEquals(entryType.label, context.getString(entryType.labelRes()))
        }
    }

    @Test
    fun `plural do chip de sync`() {
        assertEquals(
            "Sincronizado",
            SyncChipStatus.Synced.labelText().resolve(context)
        )
        assertEquals(
            "Sincronizado",
            SyncChipStatus.Pending(0).labelText().resolve(context)
        )
        assertEquals(
            "Sincronizado",
            SyncChipStatus.Pending(-1).labelText().resolve(context)
        )
        assertEquals(
            "1 alteração pendente",
            SyncChipStatus.Pending(1).labelText().resolve(context)
        )
        assertEquals(
            "3 alterações pendentes",
            SyncChipStatus.Pending(3).labelText().resolve(context)
        )
        assertEquals(
            context.getString(R.string.sync_status_failed),
            SyncChipStatus.Failed(2).labelText().resolve(context)
        )
        assertEquals(
            context.getString(R.string.sync_status_unknown),
            SyncChipStatus.Unknown.labelText().resolve(context)
        )
    }

    @Test
    fun `plural do aviso de arquivar conta`() {
        assertNull(archiveAccountActiveVaultsWarning(0))

        val oneText = archiveAccountActiveVaultsWarning(1)?.resolve(context).orEmpty()
        assertTrue(oneText.contains("1 caixinha ativa"))

        val twoText = archiveAccountActiveVaultsWarning(2)?.resolve(context).orEmpty()
        assertTrue(twoText.contains("2 caixinhas ativas"))
    }
}
