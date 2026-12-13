package com.fernando.centraldomotorista.data.repository.costcenter

import android.content.Context
import com.fernando.centraldomotorista.data.model.FixedCostCategory
import com.fernando.centraldomotorista.data.model.FixedCostPeriodicity
import com.fernando.centraldomotorista.data.model.VaultPurpose
import com.google.gson.Gson
import com.google.gson.JsonParser
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.InputStreamReader
import javax.inject.Inject
import javax.inject.Singleton

data class FixedCostTemplate(
    val key: String,
    val name: String,
    val category: String,
    val periodicity: String,
    val suggestedVaultPurpose: String,
    val hint: String? = null,
    val preseed: Boolean = false,
    val analytical: Boolean = false
) {
    fun categoryEnum(): FixedCostCategory = FixedCostCategory.fromKey(category)
    fun periodicityEnum(): FixedCostPeriodicity = FixedCostPeriodicity.fromKey(periodicity)
    fun vaultPurposeEnum(): VaultPurpose = VaultPurpose.fromKey(suggestedVaultPurpose)
}

data class FixedCostCatalog(
    val catalogVersion: Int,
    val items: List<FixedCostTemplate>
)

@Singleton
class FixedCostTemplateRepository @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val gson: Gson = Gson()
    @Volatile
    private var cachedCatalog: FixedCostCatalog? = null

    fun loadCatalog(): FixedCostCatalog {
        cachedCatalog?.let { return it }
        val jsonText = context.assets.open(ASSET_PATH).use { stream ->
            InputStreamReader(stream, Charsets.UTF_8).readText()
        }
        val catalog = parseAndValidate(jsonText, gson)
        cachedCatalog = catalog
        return catalog
    }

    companion object {
        const val ASSET_PATH = "cost_center/fixed_cost_templates.json"

        private val ALLOWED_ITEM_FIELDS = setOf(
            "key",
            "name",
            "category",
            "periodicity",
            "suggestedVaultPurpose",
            "hint",
            "preseed",
            "analytical"
        )

        fun parseAndValidate(jsonText: String, gson: Gson = Gson()): FixedCostCatalog {
            val root = JsonParser.parseString(jsonText).asJsonObject
            require(root.has("catalogVersion") && root.get("catalogVersion").asInt >= 1) {
                "catalogVersion inválido"
            }
            val itemsArray = root.getAsJsonArray("items")
            require(itemsArray != null && itemsArray.size() > 0) {
                "Catálogo sem itens"
            }
            for (element in itemsArray) {
                val obj = element.asJsonObject
                for ((fieldName, fieldVal) in obj.entrySet()) {
                    require(fieldName in ALLOWED_ITEM_FIELDS) {
                        "Campo não permitido no catálogo: $fieldName"
                    }
                    require(!(fieldVal.isJsonPrimitive && fieldVal.asJsonPrimitive.isNumber)) {
                        "Campo numérico não permitido em item do catálogo: $fieldName"
                    }
                }
            }

            val catalog = gson.fromJson(jsonText, FixedCostCatalog::class.java)
            require(catalog.items.isNotEmpty()) { "Catálogo vazio" }
            val keys = catalog.items.map { it.key }
            require(keys.distinct().size == keys.size) { "Chaves duplicadas no catálogo" }
            catalog.items.forEach { item ->
                require(item.key.isNotBlank() && item.name.isNotBlank()) { "Item inválido no catálogo" }
                require(FixedCostCategory.entries.any { it.key == item.category }) {
                    "Categoria desconhecida: ${item.category}"
                }
                require(FixedCostPeriodicity.entries.any { it.key == item.periodicity }) {
                    "Periodicidade desconhecida: ${item.periodicity}"
                }
                require(VaultPurpose.entries.any { it.key == item.suggestedVaultPurpose }) {
                    "Propósito de caixinha desconhecido: ${item.suggestedVaultPurpose}"
                }
            }
            return catalog
        }
    }
}
