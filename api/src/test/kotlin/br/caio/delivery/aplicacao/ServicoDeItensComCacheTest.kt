package br.caio.delivery.aplicacao

import br.caio.delivery.dominio.Dinheiro
import br.caio.delivery.dominio.MenuItem
import br.caio.delivery.dominio.MenuItemId
import br.caio.delivery.dominio.RestaurantId
import br.caio.delivery.infra.persistencia.RepositoriosEmMemoria
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ServicoDeItensComCacheTest {
    private val repositorios = RepositoriosEmMemoria()
    private val itensContados = ItensContados(repositorios.itens)
    private val restaurantesContados = RestaurantesContados(repositorios.restaurantes)
    private val cache = CacheFalso()
    private val restaurantes = ServicoDeRestaurantes(restaurantesContados, cache)
    private val itens = ServicoDeItens(restaurantesContados, itensContados, cache)

    @Test
    fun `acerto no cache responde sem tocar no repositorio`() =
        runBlocking {
            val restaurante = RestaurantId.novo()
            val guardados = listOf(item("A"), item("B"), item("C"))
            cache.cardapios[restaurante] = guardados

            val pagina = itens.listar(restaurante, Pagina(numero = 2, tamanho = 2))

            assertEquals(listOf(guardados[2]), pagina.itens)
            assertEquals(3, pagina.total)
            assertEquals(0, itensContados.leituras)
            assertEquals(0, restaurantesContados.consultasDeExistencia)
        }

    @Test
    fun `falta le o cardapio inteiro guarda e pagina em memoria`() =
        runBlocking {
            val cantina = restaurantes.criar("Cantina")
            val criados = listOf("Lasanha", "Nhoque", "Ravioli").map { itens.criar(cantina.id, dados(it)) }

            val pagina = itens.listar(cantina.id, Pagina(numero = 1, tamanho = 2))

            assertEquals(criados.take(2), pagina.itens)
            assertEquals(3, pagina.total)
            assertEquals(criados, cache.cardapios[cantina.id])
        }

    @Test
    fun `segunda leitura vem do cache`() =
        runBlocking {
            val cantina = restaurantes.criar("Cantina")
            itens.criar(cantina.id, dados("Lasanha"))

            itens.listar(cantina.id, Pagina())
            itens.listar(cantina.id, Pagina())

            assertEquals(1, itensContados.leituras)
        }

    @Test
    fun `restaurante inexistente na falta responde nao encontrado e nao guarda nada`() =
        runBlocking<Unit> {
            val inexistente = RestaurantId.novo()

            assertThrows<RecursoNaoEncontrado> { itens.listar(inexistente, Pagina()) }
            assertTrue(cache.cardapios.isEmpty())
        }

    @Test
    fun `toda escrita de item invalida o cardapio e a leitura seguinte ve a mudanca`() =
        runBlocking {
            val cantina = restaurantes.criar("Cantina")
            val lasanha = itens.criar(cantina.id, dados("Lasanha"))
            itens.listar(cantina.id, Pagina())

            val nhoque = itens.criar(cantina.id, dados("Nhoque"))
            assertEquals(listOf(lasanha, nhoque), itens.listar(cantina.id, Pagina()).itens)

            val lasanhaNova = itens.atualizar(cantina.id, lasanha.id, dados("Lasanha", 5000))
            assertEquals(listOf(lasanhaNova, nhoque), itens.listar(cantina.id, Pagina()).itens)

            itens.remover(cantina.id, nhoque.id)
            assertEquals(listOf(lasanhaNova), itens.listar(cantina.id, Pagina()).itens)

            assertEquals(List(4) { cantina.id }, cache.invalidados)
        }

    @Test
    fun `escrita que falha nao invalida`() =
        runBlocking<Unit> {
            val cantina = restaurantes.criar("Cantina")

            assertThrows<RecursoNaoEncontrado> { itens.atualizar(cantina.id, MenuItemId.novo(), dados("X")) }
            assertThrows<RecursoNaoEncontrado> { itens.remover(cantina.id, MenuItemId.novo()) }
            assertTrue(cache.invalidados.isEmpty())
        }

    @Test
    fun `remover restaurante invalida o cardapio e renomear nao`() =
        runBlocking {
            val cantina = restaurantes.criar("Cantina")

            restaurantes.atualizar(cantina.id, "Cantina da Nonna")
            assertTrue(cache.invalidados.isEmpty())

            restaurantes.remover(cantina.id)
            assertEquals(listOf(cantina.id), cache.invalidados)
        }

    @Test
    fun `cache que nao responde nao muda a resposta`() =
        runBlocking {
            val semCache = ServicoDeItens(repositorios.restaurantes, repositorios.itens, CacheDesligado)
            val cantina = restaurantes.criar("Cantina")
            val lasanha = itens.criar(cantina.id, dados("Lasanha"))

            assertEquals(listOf(lasanha), semCache.listar(cantina.id, Pagina()).itens)
        }

    private fun item(nome: String) = MenuItem(MenuItemId.novo(), nome, "", Dinheiro(1000))

    private fun dados(
        nome: String,
        precoCentavos: Long = 4500,
    ) = DadosDoItem(nome, "", Dinheiro(precoCentavos), disponivel = true)
}

private class CacheFalso : CacheDeCardapios {
    val cardapios = mutableMapOf<RestaurantId, List<MenuItem>>()
    val invalidados = mutableListOf<RestaurantId>()

    override suspend fun obter(restauranteId: RestaurantId) = cardapios[restauranteId]

    override suspend fun guardar(
        restauranteId: RestaurantId,
        itens: List<MenuItem>,
    ) {
        cardapios[restauranteId] = itens
    }

    override suspend fun invalidar(restauranteId: RestaurantId) {
        invalidados += restauranteId
        cardapios.remove(restauranteId)
    }
}

private class ItensContados(
    private val real: RepositorioDeItens,
) : RepositorioDeItens by real {
    var leituras = 0

    override suspend fun listar(
        restauranteId: RestaurantId,
        pagina: Pagina,
    ) = real.listar(restauranteId, pagina).also { leituras++ }

    override suspend fun listarTodos(restauranteId: RestaurantId) = real.listarTodos(restauranteId).also { leituras++ }
}

private class RestaurantesContados(
    private val real: RepositorioDeRestaurantes,
) : RepositorioDeRestaurantes by real {
    var consultasDeExistencia = 0

    override suspend fun existe(id: RestaurantId) = real.existe(id).also { consultasDeExistencia++ }
}
