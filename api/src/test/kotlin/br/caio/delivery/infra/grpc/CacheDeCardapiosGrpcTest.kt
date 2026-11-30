package br.caio.delivery.infra.grpc

import br.caio.delivery.contratos.catalogo.v1.ItemDoCardapio
import br.caio.delivery.dominio.Dinheiro
import br.caio.delivery.dominio.MenuItem
import br.caio.delivery.dominio.MenuItemId
import br.caio.delivery.dominio.RestaurantId
import io.grpc.Status
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class CacheDeCardapiosGrpcTest {
    private val catalogo = CatalogoEmProcesso()
    private val cache = catalogo.cache(prazo = 200.milliseconds)
    private val restaurante = RestaurantId.novo()

    @AfterEach
    fun encerrar() {
        cache.close()
        catalogo.close()
    }

    @Test
    fun `guarda e obtem o cardapio convertendo todos os campos`() =
        runBlocking {
            val itens =
                listOf(
                    MenuItem(MenuItemId.novo(), "Lasanha", "Bolonhesa", Dinheiro(4590), disponivel = true),
                    MenuItem(MenuItemId.novo(), "Água", "", Dinheiro(500), disponivel = false),
                )

            cache.guardar(restaurante, itens)
            assertEquals(restaurante.value.toString(), catalogo.servico.esperarGuardar())

            assertEquals(itens, cache.obter(restaurante))
        }

    @Test
    fun `falta no cache vira nulo`() =
        runBlocking {
            assertNull(cache.obter(restaurante))
        }

    @Test
    fun `invalidar chega ao servico`() =
        runBlocking {
            cache.invalidar(restaurante)

            assertEquals(restaurante.value.toString(), withTimeout(1.seconds) { catalogo.servico.invalidados.receive() })
        }

    @Test
    fun `servico mais lento que o prazo vira falta dentro do prazo`() =
        runBlocking {
            catalogo.servico.demora = 5.seconds

            val (resultado, duracao) = measureTimedValue { cache.obter(restaurante) }

            assertNull(resultado)
            assertTrue(duracao < 2.seconds, "obter levou $duracao")
            val tempoDeInvalidar = measureTimedValue { cache.invalidar(restaurante) }.duration
            assertTrue(tempoDeInvalidar < 2.seconds, "invalidar levou $tempoDeInvalidar")
        }

    @Test
    fun `guardar nao espera o servico responder`() =
        runBlocking {
            catalogo.servico.demora = 5.seconds
            catalogo.cache(prazo = 1.seconds).use { cacheComPrazoLongo ->
                val duracao = measureTimedValue { cacheComPrazoLongo.guardar(restaurante, emptyList()) }.duration

                assertTrue(duracao < 300.milliseconds, "guardar levou $duracao")
            }
        }

    @Test
    fun `o prazo vale para cada chamada e nao para a vida do adaptador`() =
        runBlocking {
            catalogo.servico.cardapios[restaurante.value.toString()] = emptyList()

            assertEquals(emptyList<MenuItem>(), cache.obter(restaurante))
            Thread.sleep(400)
            assertEquals(emptyList<MenuItem>(), cache.obter(restaurante))
        }

    @Test
    fun `servico fora do ar vira falta e no-op`() =
        runBlocking {
            catalogo.parar()

            assertNull(cache.obter(restaurante))
            cache.invalidar(restaurante)
            cache.guardar(restaurante, emptyList())
        }

    @Test
    fun `argumento recusado pelo servico nao quebra quem chama`() =
        runBlocking {
            catalogo.servico.falha = Status.INVALID_ARGUMENT.withDescription("id vazio")

            assertNull(cache.obter(restaurante))
            cache.invalidar(restaurante)
        }

    @Test
    fun `cardapio com dado corrompido no cache vira falta`() =
        runBlocking {
            catalogo.servico.cardapios[restaurante.value.toString()] =
                listOf(
                    ItemDoCardapio
                        .newBuilder()
                        .setId("nao-e-uuid")
                        .setNome("X")
                        .setPrecoCentavos(100)
                        .build(),
                )

            assertNull(cache.obter(restaurante))
        }
}
