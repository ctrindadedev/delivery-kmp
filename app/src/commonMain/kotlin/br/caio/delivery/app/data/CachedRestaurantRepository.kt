package br.caio.delivery.app.data

import br.caio.delivery.app.domain.CatalogFailure
import br.caio.delivery.app.domain.CatalogFailureKind
import br.caio.delivery.app.domain.CatalogSnapshot
import br.caio.delivery.app.domain.MenuItemInput
import br.caio.delivery.app.domain.RestaurantRepository
import br.caio.delivery.dominio.MenuItem
import br.caio.delivery.dominio.MenuItemId
import br.caio.delivery.dominio.Restaurant
import br.caio.delivery.dominio.RestaurantId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal interface CatalogCache {
    suspend fun read(): List<Restaurant>?

    suspend fun write(restaurants: List<Restaurant>)
}

internal class CachedRestaurantRepository(
    private val remote: RestaurantRepository,
    private val cache: CatalogCache,
) : RestaurantRepository {
    private val mutex = Mutex()

    override suspend fun listRestaurants(): List<Restaurant> = loadCatalog().restaurants

    override suspend fun loadCatalog(): CatalogSnapshot =
        mutex.withLock {
            try {
                val restaurants = remote.listRestaurants()
                cache.write(restaurants)
                CatalogSnapshot(restaurants)
            } catch (failure: CatalogFailure) {
                if (failure.kind != CatalogFailureKind.NoConnection) throw failure
                CatalogSnapshot(cache.read() ?: throw failure, offline = true)
            }
        }

    override suspend fun saveRestaurant(
        restaurantId: RestaurantId?,
        name: String,
    ): Restaurant =
        mutex.withLock {
            val saved = remote.saveRestaurant(restaurantId, name)
            val snapshot = cache.read()
            if (snapshot != null) {
                val updated =
                    if (restaurantId == null) {
                        snapshot + saved
                    } else {
                        snapshot.map { if (it.id == restaurantId) saved.copy(itens = it.itens) else it }
                    }
                cache.write(updated)
            }
            saved
        }

    override suspend fun saveMenuItem(
        restaurantId: RestaurantId,
        menuItemId: MenuItemId?,
        item: MenuItemInput,
    ): MenuItem =
        mutex.withLock {
            val saved = remote.saveMenuItem(restaurantId, menuItemId, item)
            val snapshot = cache.read()
            if (snapshot != null) {
                cache.write(
                    snapshot.map {
                        if (it.id == restaurantId) it.withSavedItem(saved, menuItemId) else it
                    },
                )
            }
            saved
        }
}

private fun Restaurant.withSavedItem(
    saved: MenuItem,
    previousId: MenuItemId?,
): Restaurant =
    copy(
        itens = if (previousId == null) itens + saved else itens.map { if (it.id == previousId) saved else it },
    )
