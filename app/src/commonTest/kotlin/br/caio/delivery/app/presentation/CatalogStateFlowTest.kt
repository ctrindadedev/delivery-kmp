package br.caio.delivery.app.presentation

import app.cash.turbine.test
import br.caio.delivery.app.data.InMemoryRestaurantRepository
import br.caio.delivery.app.domain.CatalogFailure
import br.caio.delivery.app.domain.CatalogFailureKind
import br.caio.delivery.app.domain.CatalogSnapshot
import br.caio.delivery.app.domain.RestaurantRepository
import br.caio.delivery.app.runViewModelTest
import br.caio.delivery.dominio.Restaurant
import br.caio.delivery.dominio.RestaurantId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogStateFlowTest {
    private val restaurant = Restaurant(RestaurantId.novo(), "Bistrô do Porto")

    @Test
    fun emitsLoadingAndThenTheLoadedCatalog() =
        runViewModelTest {
            val model = modelWith(Result.success(listOf(restaurant)))

            model.uiState.test {
                assertEquals(RestaurantListStatus.Loading, awaitItem().status)
                val loaded = awaitItem()
                assertEquals(RestaurantListStatus.Success, loaded.status)
                assertEquals(listOf(restaurant), loaded.restaurants)
            }
        }

    @Test
    fun emitsEmptyWhenThereAreNoRestaurants() =
        runViewModelTest {
            modelWith(Result.success(emptyList())).uiState.test {
                assertEquals(RestaurantListStatus.Loading, awaitItem().status)
                val empty = awaitItem()
                assertEquals(RestaurantListStatus.Empty, empty.status)
                assertTrue(empty.restaurants.isEmpty())
            }
        }

    @Test
    fun emitsConnectionFailureWhenTheServerCannotBeReached() =
        runViewModelTest {
            modelWith(failure(CatalogFailureKind.NoConnection)).uiState.test {
                assertEquals(RestaurantListStatus.Loading, awaitItem().status)
                assertEquals(RestaurantListStatus.Error(CatalogFailureKind.NoConnection), awaitItem().status)
            }
        }

    @Test
    fun emitsInvalidResponseAsItsOwnFailure() =
        runViewModelTest {
            modelWith(failure(CatalogFailureKind.InvalidResponse)).uiState.test {
                assertEquals(RestaurantListStatus.Loading, awaitItem().status)
                assertEquals(RestaurantListStatus.Error(CatalogFailureKind.InvalidResponse), awaitItem().status)
            }
        }

    @Test
    fun retryEmitsLoadingThenRecoversFromTheFailure() =
        runViewModelTest {
            val model = modelWith(failure(CatalogFailureKind.NoConnection), Result.success(listOf(restaurant)))

            model.uiState.test {
                assertEquals(RestaurantListStatus.Loading, awaitItem().status)
                assertEquals(RestaurantListStatus.Error(CatalogFailureKind.NoConnection), awaitItem().status)
                runCurrent()
                model.reload()

                assertEquals(RestaurantListStatus.Loading, awaitItem().status)
                assertEquals(listOf(restaurant), awaitItem().restaurants)
            }
        }

    @Test
    fun searchAndSelectionEmitNewStateWithoutChangingTheCatalog() =
        runViewModelTest {
            val model = modelWith(Result.success(listOf(restaurant)))

            model.uiState.test {
                awaitItem()
                awaitItem()

                model.updateQuery("porto")
                val filtered = awaitItem()
                assertEquals("porto", filtered.query)
                assertEquals(listOf(restaurant), filtered.visibleRestaurants)

                model.selectRestaurant(restaurant.id)
                val selected = awaitItem()
                assertEquals(restaurant.id, selected.selectedRestaurantId)
                assertEquals(listOf(restaurant), selected.restaurants)
            }
        }

    private fun modelWith(
        response: Result<List<Restaurant>>,
        retryResponse: Result<List<Restaurant>>? = null,
    ) = RestaurantListViewModel(ScriptedCatalog(listOfNotNull(response, retryResponse)))
}

private fun failure(kind: CatalogFailureKind): Result<List<Restaurant>> =
    Result.failure(CatalogFailure(kind, IllegalStateException("Falha simulada")))

private class ScriptedCatalog(
    responses: List<Result<List<Restaurant>>>,
) : RestaurantRepository by InMemoryRestaurantRepository(emptyList()) {
    private val pending = ArrayDeque(responses)

    override suspend fun loadCatalog(): CatalogSnapshot = CatalogSnapshot(listRestaurants())

    override suspend fun listRestaurants(): List<Restaurant> {
        delay(50)
        return pending.removeFirst().getOrThrow()
    }
}
