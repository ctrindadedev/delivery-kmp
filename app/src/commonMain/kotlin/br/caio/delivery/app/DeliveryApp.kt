package br.caio.delivery.app

import androidx.compose.runtime.Composable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.viewmodel.compose.viewModel
import br.caio.delivery.app.data.CachedRestaurantRepository
import br.caio.delivery.app.data.DataStoreCatalogCache
import br.caio.delivery.app.data.RemoteRestaurantRepository
import br.caio.delivery.app.data.createDeliveryHttpClient
import br.caio.delivery.app.data.deliveryApiUrl
import br.caio.delivery.app.domain.RestaurantRepository
import br.caio.delivery.app.presentation.DeliveryScreen
import br.caio.delivery.app.presentation.RestaurantListViewModel

@Composable
internal fun DeliveryApp(catalogStore: DataStore<Preferences>) {
    DeliveryScreen(
        listViewModel =
            viewModel {
                val client = createDeliveryHttpClient()
                val remote = RemoteRestaurantRepository(client, deliveryApiUrl)
                val cache = DataStoreCatalogCache(catalogStore, deliveryApiUrl)
                createListViewModel(CachedRestaurantRepository(remote, cache)).also { model ->
                    model.addCloseable(AutoCloseable { client.close() })
                }
            },
    )
}

internal fun createListViewModel(repository: RestaurantRepository) = RestaurantListViewModel(repository)
