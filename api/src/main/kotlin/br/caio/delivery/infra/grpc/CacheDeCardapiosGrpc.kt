package br.caio.delivery.infra.grpc

import br.caio.delivery.aplicacao.CacheDeCardapios
import br.caio.delivery.contratos.catalogo.v1.CatalogoServiceGrpcKt.CatalogoServiceCoroutineStub
import br.caio.delivery.contratos.catalogo.v1.GuardarCardapioRequest
import br.caio.delivery.contratos.catalogo.v1.InvalidarCardapioRequest
import br.caio.delivery.contratos.catalogo.v1.ItemDoCardapio
import br.caio.delivery.contratos.catalogo.v1.ObterCardapioRequest
import br.caio.delivery.dominio.Dinheiro
import br.caio.delivery.dominio.MenuItem
import br.caio.delivery.dominio.MenuItemId
import br.caio.delivery.dominio.RestaurantId
import io.grpc.ManagedChannel
import io.grpc.Status
import io.grpc.StatusException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

class CacheDeCardapiosGrpc(
    private val canal: ManagedChannel,
    private val prazo: Duration,
) : CacheDeCardapios,
    AutoCloseable {
    private val stub = CatalogoServiceCoroutineStub(canal)
    private val segundoPlano = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun obter(restauranteId: RestaurantId): List<MenuItem>? =
        chamar("obter", restauranteId, falha = null) {
            val pedido = ObterCardapioRequest.newBuilder().setRestauranteId(restauranteId.paraContrato()).build()
            comPrazo()
                .obterCardapio(pedido)
                .cardapio.itensList
                .map { it.paraDominio() }
        }

    override suspend fun guardar(
        restauranteId: RestaurantId,
        itens: List<MenuItem>,
    ) {
        val pedido =
            GuardarCardapioRequest
                .newBuilder()
                .setRestauranteId(restauranteId.paraContrato())
                .addAllItens(itens.map { it.paraContrato() })
                .build()
        segundoPlano.launch {
            chamar("guardar", restauranteId, falha = Unit) { comPrazo().guardarCardapio(pedido) }
        }
    }

    override suspend fun invalidar(restauranteId: RestaurantId) {
        chamar("invalidar", restauranteId, falha = Unit) {
            val pedido = InvalidarCardapioRequest.newBuilder().setRestauranteId(restauranteId.paraContrato()).build()
            comPrazo().invalidarCardapio(pedido)
        }
    }

    override fun close() {
        segundoPlano.cancel()
        canal.shutdown()
        if (!canal.awaitTermination(PRAZO_DE_ENCERRAMENTO.inWholeMilliseconds, TimeUnit.MILLISECONDS)) {
            canal.shutdownNow()
        }
    }

    private fun comPrazo() = stub.withDeadlineAfter(prazo.inWholeMilliseconds, TimeUnit.MILLISECONDS)

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> chamar(
        operacao: String,
        restauranteId: RestaurantId,
        falha: T,
        bloco: suspend () -> T,
    ): T =
        try {
            bloco()
        } catch (erro: CancellationException) {
            throw erro
        } catch (erro: StatusException) {
            registrar(operacao, restauranteId, erro.status)
            falha
        } catch (erro: Exception) {
            log.error("Cache de cardápios: falha inesperada em {} ({}), seguindo sem cache", operacao, restauranteId.value, erro)
            falha
        }

    private fun registrar(
        operacao: String,
        restauranteId: RestaurantId,
        status: Status,
    ) {
        when (status.code) {
            Status.Code.NOT_FOUND -> Unit
            Status.Code.UNAVAILABLE, Status.Code.DEADLINE_EXCEEDED ->
                log.warn("Cache de cardápios indisponível em {} ({}): {}", operacao, restauranteId.value, status.code)
            Status.Code.INVALID_ARGUMENT ->
                log.error("Cache de cardápios recusou {} ({}): {}", operacao, restauranteId.value, status.description)
            else ->
                log.error("Cache de cardápios falhou em {} ({}): {} {}", operacao, restauranteId.value, status.code, status.description)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger(CacheDeCardapiosGrpc::class.java)
        val PRAZO_DE_ENCERRAMENTO = 5.seconds
    }
}

private fun RestaurantId.paraContrato() = value.toString()

private fun MenuItem.paraContrato() =
    ItemDoCardapio
        .newBuilder()
        .setId(id.value.toString())
        .setNome(nome)
        .setDescricao(descricao)
        .setPrecoCentavos(preco.centavos)
        .setDisponivel(disponivel)
        .build()

private fun ItemDoCardapio.paraDominio() =
    MenuItem(
        id = MenuItemId(Uuid.parse(id)),
        nome = nome,
        descricao = descricao,
        preco = Dinheiro(precoCentavos),
        disponivel = disponivel,
    )
