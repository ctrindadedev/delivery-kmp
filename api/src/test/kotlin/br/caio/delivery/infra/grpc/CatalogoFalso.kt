package br.caio.delivery.infra.grpc

import br.caio.delivery.contratos.catalogo.v1.Cardapio
import br.caio.delivery.contratos.catalogo.v1.CatalogoServiceGrpcKt.CatalogoServiceCoroutineImplBase
import br.caio.delivery.contratos.catalogo.v1.GuardarCardapioRequest
import br.caio.delivery.contratos.catalogo.v1.GuardarCardapioResponse
import br.caio.delivery.contratos.catalogo.v1.InvalidarCardapioRequest
import br.caio.delivery.contratos.catalogo.v1.InvalidarCardapioResponse
import br.caio.delivery.contratos.catalogo.v1.ItemDoCardapio
import br.caio.delivery.contratos.catalogo.v1.ObterCardapioRequest
import br.caio.delivery.contratos.catalogo.v1.ObterCardapioResponse
import io.grpc.Server
import io.grpc.Status
import io.grpc.StatusException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class CatalogoFalso(
    var demora: Duration = Duration.ZERO,
    var falha: Status? = null,
) : CatalogoServiceCoroutineImplBase() {
    val cardapios = ConcurrentHashMap<String, List<ItemDoCardapio>>()
    val invalidados = Channel<String>(Channel.UNLIMITED)
    val obtidos = AtomicInteger()
    private val guardados = Channel<String>(Channel.UNLIMITED)

    override suspend fun obterCardapio(request: ObterCardapioRequest): ObterCardapioResponse {
        responderComo()
        obtidos.incrementAndGet()
        val itens = cardapios[request.restauranteId] ?: throw StatusException(Status.NOT_FOUND)
        return ObterCardapioResponse
            .newBuilder()
            .setCardapio(Cardapio.newBuilder().setRestauranteId(request.restauranteId).addAllItens(itens))
            .build()
    }

    override suspend fun guardarCardapio(request: GuardarCardapioRequest): GuardarCardapioResponse {
        responderComo()
        cardapios[request.restauranteId] = request.itensList
        guardados.send(request.restauranteId)
        return GuardarCardapioResponse.getDefaultInstance()
    }

    override suspend fun invalidarCardapio(request: InvalidarCardapioRequest): InvalidarCardapioResponse {
        responderComo()
        val removido = cardapios.remove(request.restauranteId) != null
        invalidados.send(request.restauranteId)
        return InvalidarCardapioResponse.newBuilder().setRemovido(removido).build()
    }

    suspend fun esperarGuardar(): String = withTimeout(5.seconds) { guardados.receive() }

    private suspend fun responderComo() {
        if (demora > Duration.ZERO) delay(demora)
        falha?.let { throw StatusException(it) }
    }
}

class CatalogoEmProcesso(
    val servico: CatalogoFalso = CatalogoFalso(),
) : AutoCloseable {
    private val nome = InProcessServerBuilder.generateName()
    private val servidor: Server =
        InProcessServerBuilder
            .forName(nome)
            .addService(servico)
            .build()
            .start()

    fun cache(prazo: Duration) = CacheDeCardapiosGrpc(InProcessChannelBuilder.forName(nome).build(), prazo)

    fun parar() {
        servidor.shutdownNow().awaitTermination()
    }

    override fun close() = parar()
}
