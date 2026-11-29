package br.caio.delivery.infra.http

import br.caio.delivery.aplicacao.RepositorioDeItens
import br.caio.delivery.dominio.RestaurantId
import br.caio.delivery.infra.grpc.CatalogoEmProcesso
import br.caio.delivery.infra.grpc.CatalogoFalso
import br.caio.delivery.infra.grpc.ConfiguracaoDoCatalogo
import br.caio.delivery.infra.persistencia.RepositoriosEmMemoria
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class RotasComCacheDeCardapiosTest {
    private val repositorios = RepositoriosEmMemoria()

    @Test
    fun `segunda leitura do cardapio vem do cache`() {
        val leiturasNoBanco = AtomicInteger()
        val itensContados =
            object : RepositorioDeItens by repositorios.itens {
                override suspend fun listarTodos(restauranteId: RestaurantId) =
                    repositorios.itens.listarTodos(restauranteId).also { leiturasNoBanco.incrementAndGet() }
            }
        CatalogoEmProcesso().use { catalogo ->
            catalogo.cache(prazo = 300.milliseconds).use { cache ->
                testarApi(repositorios.restaurantes, itensContados, cache) {
                    val restaurante = client.criarRestaurante("Cantina").id()
                    client.criarItem(restaurante, "Lasanha", 4500)

                    val primeira = client.get("/restaurantes/$restaurante/itens").json()
                    catalogo.servico.esperarGuardar()
                    val segunda = client.get("/restaurantes/$restaurante/itens").json()

                    assertEquals(listOf("Lasanha"), segunda.nomes())
                    assertEquals(primeira, segunda)
                    assertEquals(1, leiturasNoBanco.get())
                }
            }
        }
    }

    @Test
    fun `catalogo mais lento que o prazo nao atrasa a leitura do cardapio`() {
        CatalogoEmProcesso(CatalogoFalso(demora = 5.seconds)).use { catalogo ->
            catalogo.cache(prazo = 200.milliseconds).use { cache ->
                testarApi(repositorios.restaurantes, repositorios.itens, cache) {
                    val restaurante = client.criarRestaurante("Cantina").id()
                    client.criarItem(restaurante, "Lasanha", 4500)

                    val (resposta, duracao) = measureTimedValue { client.get("/restaurantes/$restaurante/itens") }

                    assertEquals(HttpStatusCode.OK, resposta.status)
                    assertEquals(listOf("Lasanha"), resposta.json().nomes())
                    assertTrue(duracao < 2.seconds, "GET levou $duracao com prazo de 200ms")
                }
            }
        }
    }

    @Test
    fun `catalogo sem ninguem escutando nao derruba a rota de itens`() {
        val portaLivre = ServerSocket(0).use { it.localPort }
        ConfiguracaoDoCatalogo("localhost:$portaLivre", 300.milliseconds).conectar().use { cache ->
            testarApi(repositorios.restaurantes, repositorios.itens, cache) {
                val restaurante = client.criarRestaurante("Cantina").id()
                assertEquals(HttpStatusCode.Created, client.criarItem(restaurante, "Lasanha", 4500).status)

                val resposta = client.get("/restaurantes/$restaurante/itens")

                assertEquals(HttpStatusCode.OK, resposta.status)
                assertEquals(listOf("Lasanha"), resposta.json().nomes())
            }
        }
    }
}
