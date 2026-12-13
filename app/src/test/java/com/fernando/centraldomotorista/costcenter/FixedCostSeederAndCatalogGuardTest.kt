package com.fernando.centraldomotorista.costcenter

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fernando.centraldomotorista.data.local.CostCenterDatabase
import com.fernando.centraldomotorista.data.local.costcenter.toEntity
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostRepository
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostSeeder
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostTemplate
import com.fernando.centraldomotorista.data.repository.costcenter.FixedCostTemplateRepository
import com.fernando.centraldomotorista.data.repository.costcenter.LedgerRepository
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FixedCostSeederAndCatalogGuardTest {

    private lateinit var context: Context
    private lateinit var dbExecutor: ExecutorService
    private lateinit var db: CostCenterDatabase
    private lateinit var templateRepository: FixedCostTemplateRepository
    private lateinit var fixedCostRepository: FixedCostRepository
    private lateinit var seeder: FixedCostSeeder

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        dbExecutor = Executors.newSingleThreadExecutor()
        db = createInMemoryCostCenterDb(context, dbExecutor, dbExecutor)
        db.openHelper.writableDatabase
        val session = FakeUserSession("usr-seed-1")
        val dbProvider = FakeLocalDatabaseProvider(db)
        val syncScheduler = createTestSyncScheduler(context)
        val ledgerRepository = LedgerRepository(dbProvider, session, syncScheduler)
        templateRepository = FixedCostTemplateRepository(context)
        fixedCostRepository = FixedCostRepository(dbProvider, session, ledgerRepository, syncScheduler)
        seeder = FixedCostSeeder(dbProvider, session, templateRepository, syncScheduler)
    }

    @After
    fun tearDown() {
        runCatching {
            dbExecutor.shutdown()
            dbExecutor.awaitTermination(2, TimeUnit.SECONDS)
        }
        runCatching { db.close() }
    }

    @Test
    fun `guarda anti-valor garante nenhum campo monetario no JSON nem em FixedCostTemplate e chaves iguais a secao 7`() {
        val jsonText = context.assets.open(FixedCostTemplateRepository.ASSET_PATH).bufferedReader().use { it.readText() }
        val root = JsonParser.parseString(jsonText).asJsonObject
        val items = root.getAsJsonArray("items")
        for (el in items) {
            val obj = el.asJsonObject
            for ((field, value) in obj.entrySet()) {
                assertFalse(
                    "Item do catálogo não pode conter campo numérico ($field)",
                    value.isJsonPrimitive && value.asJsonPrimitive.isNumber
                )
            }
        }

        FixedCostTemplate::class.java.declaredFields
            .filter { !it.isSynthetic && !java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .forEach { field ->
            val type = field.type
            assertFalse(
                "FixedCostTemplate não pode ter propriedade numérica/monetária (${field.name})",
                type == BigDecimal::class.java ||
                    type == Double::class.java ||
                    type == java.lang.Double::class.java ||
                    type == Float::class.java ||
                    type == java.lang.Float::class.java ||
                    type == Int::class.java ||
                    type == java.lang.Integer::class.java ||
                    type == Long::class.java ||
                    type == java.lang.Long::class.java
            )
        }

        val catalog = templateRepository.loadCatalog()
        assertEquals(33, catalog.items.size)

        val planFile = listOf(
            File("docs/plano-centro-de-custos.md"),
            File("../docs/plano-centro-de-custos.md")
        ).firstOrNull { it.exists() }
        assertNotNull("docs/plano-centro-de-custos.md deve existir para conferência", planFile)

        val planText = planFile!!.readText()
        val section7Start = planText.indexOf("## 7. Catálogo de custos fixos")
        val section8Start = planText.indexOf("## 8. Regras globais")
        val section7 = planText.substring(section7Start, section8Start)
        val planKeys = Regex("""^\|\s*`([a-z0-9_]+)`\s*\|""", RegexOption.MULTILINE)
            .findAll(section7)
            .map { it.groupValues[1] }
            .filter { it != "key" }
            .toList()

        assertEquals(planKeys, catalog.items.map { it.key })
    }

    @Test
    fun `seeder cria preseed sem valor, nao duplica, respeita dismissed e permite readicionar pelo catalogo`() = runTest {
        val today = LocalDate.of(2026, 6, 15)
        val catalog = templateRepository.loadCatalog()
        val expectedPreseedKeys = catalog.items.filter { it.preseed }.map { it.key }.toSet()

        val inserted1 = seeder.seedIfNeeded(today)
        assertEquals(expectedPreseedKeys.size, inserted1)

        val costs1 = fixedCostRepository.observeAll().first()
        assertEquals(expectedPreseedKeys, costs1.mapNotNull { it.catalogKey }.toSet())
        assertTrue(costs1.all { it.startDate == null })
        assertTrue(fixedCostRepository.observeAllVersions().first().isEmpty())

        val settings1 = db.costCenterSettingsDao().getByUserId("usr-seed-1")
        assertNotNull(settings1)
        assertEquals(today, settings1!!.costCenterStartedOn)

        // Segunda execução não duplica
        val inserted2 = seeder.seedIfNeeded(today)
        assertEquals(0, inserted2)
        assertEquals(expectedPreseedKeys.size, fixedCostRepository.observeAll().first().size)

        // Excluir item pré-cadastrado grava em dismissed_seed_keys e não volta em nova semeadura
        val ipva = costs1.first { it.catalogKey == "ipva" }
        fixedCostRepository.softDelete(ipva.id)
        val settingsAfterDelete = db.costCenterSettingsDao().getByUserId("usr-seed-1")!!.toDomain()
        assertTrue("ipva" in settingsAfterDelete.dismissedSeedKeys)

        // Simula nova versão de catálogo: item excluído NÃO volta
        db.costCenterSettingsDao().upsert(
            settingsAfterDelete.copy(seededCatalogVersion = 0).toEntity()
        )
        seeder.seedIfNeeded(today)
        val activeAfterReseed = fixedCostRepository.observeActive().first()
        assertFalse(activeAfterReseed.any { it.catalogKey == "ipva" })

        // Readicionar pelo catálogo funciona e remove de dismissed
        val ipvaTemplate = catalog.items.first { it.key == "ipva" }
        fixedCostRepository.addFromCatalog(ipvaTemplate)
        val activeAfterReadd = fixedCostRepository.observeActive().first()
        assertTrue(activeAfterReadd.any { it.catalogKey == "ipva" })
        val settingsAfterReadd = db.costCenterSettingsDao().getByUserId("usr-seed-1")!!.toDomain()
        assertFalse("ipva" in settingsAfterReadd.dismissedSeedKeys)
    }
}
