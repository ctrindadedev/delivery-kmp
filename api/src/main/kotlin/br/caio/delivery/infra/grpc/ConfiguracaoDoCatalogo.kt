package br.caio.delivery.infra.grpc

import io.grpc.ManagedChannelBuilder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

data class ConfiguracaoDoCatalogo(
    val endereco: String,
    val prazo: Duration,
) {
    fun conectar() =
        CacheDeCardapiosGrpc(
            canal =
                ManagedChannelBuilder
                    .forTarget(endereco)
                    .usePlaintext()
                    .build()
                    .also { it.getState(true) },
            prazo = prazo,
        )

    companion object {
        val PRAZO_PADRAO = 300.milliseconds

        fun doAmbiente(ambiente: (String) -> String? = System::getenv): ConfiguracaoDoCatalogo? {
            val endereco = ambiente("CATALOGO_ENDERECO")?.takeIf { it.isNotBlank() } ?: return null
            val prazo =
                ambiente("CATALOGO_PRAZO_MS")?.let { valor ->
                    valor.toLongOrNull()?.takeIf { it > 0 }?.milliseconds
                        ?: throw IllegalArgumentException("CATALOGO_PRAZO_MS=\"$valor\": precisa ser um inteiro positivo em milissegundos")
                } ?: PRAZO_PADRAO
            return ConfiguracaoDoCatalogo(endereco, prazo)
        }
    }
}
