package br.caio.delivery.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import br.caio.delivery.dominio.MenuItem
import br.caio.delivery.dominio.Restaurant
import kotlinx.coroutines.flow.first
import kotlinx.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okio.Path.Companion.toPath
import kotlin.uuid.ExperimentalUuidApi

internal fun createCatalogStore(file: String): DataStore<Preferences> =
    PreferenceDataStoreFactory.createWithPath(produceFile = { file.toPath() })

internal class DataStoreCatalogCache(
    private val store: DataStore<Preferences>,
    apiUrl: String,
) : CatalogCache {
    private val key = stringPreferencesKey("catalog:${apiUrl.trimEnd('/')}")

    override suspend fun read(): List<Restaurant>? =
        try {
            store.data.first()[key]?.let { encoded ->
                Json.decodeFromString<List<CachedRestaurant>>(encoded).map { it.toDomain() }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    override suspend fun write(restaurants: List<Restaurant>) {
        try {
            val payload = Json.encodeToString(restaurants.map { it.toCache() })
            store.edit { it[key] = payload }
        } catch (_: IOException) {
            return
        }
    }
}

@Serializable
private data class CachedRestaurant(
    val restaurant: RestaurantResponse,
    val items: List<MenuItemResponse>,
) {
    fun toDomain(): Restaurant = restaurant.toDomain(items.map(MenuItemResponse::toDomain))
}

@OptIn(ExperimentalUuidApi::class)
private fun Restaurant.toCache(): CachedRestaurant {
    val summary = RestaurantResponse(id.value.toString(), nome)
    return CachedRestaurant(summary, itens.map { it.toCache() })
}

@OptIn(ExperimentalUuidApi::class)
private fun MenuItem.toCache() = MenuItemResponse(id.value.toString(), nome, descricao, preco.centavos, disponivel)
