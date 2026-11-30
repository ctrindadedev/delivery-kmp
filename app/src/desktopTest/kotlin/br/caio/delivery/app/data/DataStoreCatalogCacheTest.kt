package br.caio.delivery.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import br.caio.delivery.dominio.Dinheiro
import br.caio.delivery.dominio.MenuItem
import br.caio.delivery.dominio.MenuItemId
import br.caio.delivery.dominio.Restaurant
import br.caio.delivery.dominio.RestaurantId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DataStoreCatalogCacheTest {
    @Test
    fun restaurantsAndItemsSurviveReopeningTheStore() =
        runTest {
            val folder = Files.createTempDirectory("delivery-catalog").toFile()
            val path = File(folder, "catalog.preferences_pb")
            val item = MenuItem(MenuItemId.novo(), "Suco", "Natural", Dinheiro(850))
            val restaurant = Restaurant(RestaurantId.novo(), "Bistrô", listOf(item))
            try {
                withStore(path) { it.write(listOf(restaurant)) }
                withStore(path) { assertEquals(listOf(restaurant), it.read()) }
                withStore(path, url = "http://other") { assertNull(it.read()) }
            } finally {
                Files.deleteIfExists(path.toPath())
                Files.deleteIfExists(folder.toPath())
            }
        }

    private suspend fun withStore(
        file: File,
        url: String = "http://localhost:8080",
        action: suspend (DataStoreCatalogCache) -> Unit,
    ) {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job), produceFile = { file })
        try {
            action(DataStoreCatalogCache(store, url))
        } finally {
            job.cancelAndJoin()
        }
    }
}
