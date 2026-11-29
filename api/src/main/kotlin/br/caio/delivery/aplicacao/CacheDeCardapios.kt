package br.caio.delivery.aplicacao

import br.caio.delivery.dominio.MenuItem
import br.caio.delivery.dominio.RestaurantId

interface CacheDeCardapios {
    suspend fun obter(restauranteId: RestaurantId): List<MenuItem>?

    suspend fun guardar(
        restauranteId: RestaurantId,
        itens: List<MenuItem>,
    )

    suspend fun invalidar(restauranteId: RestaurantId)
}

object CacheDesligado : CacheDeCardapios {
    override suspend fun obter(restauranteId: RestaurantId): List<MenuItem>? = null

    override suspend fun guardar(
        restauranteId: RestaurantId,
        itens: List<MenuItem>,
    ) = Unit

    override suspend fun invalidar(restauranteId: RestaurantId) = Unit
}
