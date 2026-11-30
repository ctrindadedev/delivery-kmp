package br.caio.delivery.app.data

import br.caio.delivery.app.domain.CatalogFailure
import br.caio.delivery.app.domain.CatalogFailureKind
import br.caio.delivery.app.domain.RestaurantRepository
import br.caio.delivery.dominio.Restaurant
import br.caio.delivery.dominio.RestaurantId
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CachedRestaurantRepositoryTest {
    @Test
    fun savesOnlineCatalogAndReloadsItWhenConnectionFails() =
        runTest {
            val restaurant = Restaurant(RestaurantId.novo(), "Bistrô")
            val remote = SwitchableCatalog(InMemoryRestaurantRepository(listOf(restaurant)))
            val cache = MemoryCatalogCache()
            val online = CachedRestaurantRepository(remote, cache)
            assertFalse(online.loadCatalog().offline)
            online.saveRestaurant(restaurant.id, "Bistrô do Porto")

            remote.failure = CatalogFailureKind.NoConnection
            val offline = CachedRestaurantRepository(remote, cache).loadCatalog()
            assertTrue(offline.offline)
            assertEquals(listOf(restaurant.copy(nome = "Bistrô do Porto")), offline.restaurants)
        }

    @Test
    fun showsConnectionErrorWhenThereIsNoSnapshot() =
        runTest {
            val remote = SwitchableCatalog(InMemoryRestaurantRepository(emptyList()))
            remote.failure = CatalogFailureKind.NoConnection
            val repository = CachedRestaurantRepository(remote, MemoryCatalogCache())

            val failure = assertFailsWith<CatalogFailure> { repository.loadCatalog() }
            assertEquals(CatalogFailureKind.NoConnection, failure.kind)
        }

    @Test
    fun invalidResponseDoesNotSilentlyUseCache() =
        runTest {
            val remote = SwitchableCatalog(InMemoryRestaurantRepository(emptyList()))
            val repository = CachedRestaurantRepository(remote, MemoryCatalogCache())
            repository.loadCatalog()
            remote.failure = CatalogFailureKind.InvalidResponse

            val failure = assertFailsWith<CatalogFailure> { repository.loadCatalog() }
            assertEquals(CatalogFailureKind.InvalidResponse, failure.kind)
        }
}

private class MemoryCatalogCache : CatalogCache {
    private var saved: List<Restaurant>? = null

    override suspend fun read(): List<Restaurant>? = saved

    override suspend fun write(restaurants: List<Restaurant>) {
        saved = restaurants
    }
}

private class SwitchableCatalog(
    private val delegate: RestaurantRepository,
) : RestaurantRepository by delegate {
    var failure: CatalogFailureKind? = null

    override suspend fun listRestaurants(): List<Restaurant> {
        failure?.let { throw CatalogFailure(it, IllegalStateException("Falha simulada")) }
        return delegate.listRestaurants()
    }
}
