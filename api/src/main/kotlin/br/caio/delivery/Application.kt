package br.caio.delivery

import br.caio.delivery.aplicacao.CacheDeCardapios
import br.caio.delivery.aplicacao.CacheDesligado
import br.caio.delivery.aplicacao.RepositorioDeItens
import br.caio.delivery.aplicacao.RepositorioDeRestaurantes
import br.caio.delivery.aplicacao.ServicoDeItens
import br.caio.delivery.aplicacao.ServicoDeRestaurantes
import br.caio.delivery.infra.grpc.ConfiguracaoDoCatalogo
import br.caio.delivery.infra.http.configureOpenApi
import br.caio.delivery.infra.http.configureRouting
import br.caio.delivery.infra.http.configureSerialization
import br.caio.delivery.infra.http.configureStatusPages
import br.caio.delivery.infra.persistencia.BancoDeDados
import br.caio.delivery.infra.persistencia.ConfiguracaoDoBanco
import br.caio.delivery.infra.persistencia.RepositorioExposedDeItens
import br.caio.delivery.infra.persistencia.RepositorioExposedDeRestaurantes
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopped
import io.ktor.server.application.log
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty

private const val PORTA_PADRAO = 8080

fun main() {
    embeddedServer(
        factory = Netty,
        port = System.getenv("PORT")?.toIntOrNull() ?: PORTA_PADRAO,
        host = "0.0.0.0",
        module = Application::module,
    ).start(wait = true)
}

fun Application.module() {
    val banco = BancoDeDados.conectar(ConfiguracaoDoBanco.doAmbiente())
    monitor.subscribe(ApplicationStopped) { banco.close() }

    val catalogo = ConfiguracaoDoCatalogo.doAmbiente()
    val cache =
        if (catalogo == null) {
            log.info("CATALOGO_ENDERECO não definido: API sem cache de cardápios")
            CacheDesligado
        } else {
            log.info("Cache de cardápios em {} (prazo {})", catalogo.endereco, catalogo.prazo)
            catalogo.conectar().also { adaptador -> monitor.subscribe(ApplicationStopped) { adaptador.close() } }
        }

    moduloHttp(
        restaurantes = RepositorioExposedDeRestaurantes(banco.database),
        itens = RepositorioExposedDeItens(banco.database),
        cache = cache,
    )
}

fun Application.moduloHttp(
    restaurantes: RepositorioDeRestaurantes,
    itens: RepositorioDeItens,
    cache: CacheDeCardapios = CacheDesligado,
) {
    configureSerialization()
    configureStatusPages()
    configureOpenApi()
    configureRouting(ServicoDeRestaurantes(restaurantes, cache), ServicoDeItens(restaurantes, itens, cache))
}
