package br.caio.delivery.infra.persistencia

import java.net.URI
import java.net.URISyntaxException

data class ConfiguracaoDoBanco(
    val url: String,
    val usuario: String,
    val senha: String,
) {
    override fun toString() = "ConfiguracaoDoBanco(url=$url, usuario=$usuario, senha=***)"

    companion object {
        private const val URL_PADRAO = "jdbc:postgresql://localhost:5432/delivery"
        private const val USUARIO_PADRAO = "delivery"
        private const val SENHA_PADRAO = "delivery"
        private val ESQUEMAS_POSTGRES = setOf("postgres", "postgresql")
        private val PARAMETROS_SO_DO_LIBPQ = setOf("channel_binding")

        fun doAmbiente(ambiente: (String) -> String? = System::getenv): ConfiguracaoDoBanco {
            val conexao = ambiente("DATABASE_URL")?.let(::interpretarUrl)
            return ConfiguracaoDoBanco(
                url = conexao?.url ?: URL_PADRAO,
                usuario = ambiente("DATABASE_USER") ?: conexao?.usuario ?: USUARIO_PADRAO,
                senha = ambiente("DATABASE_PASSWORD") ?: conexao?.senha ?: SENHA_PADRAO,
            )
        }

        private fun interpretarUrl(url: String): UrlInterpretada {
            val semJdbc = url.removePrefix("jdbc:")
            if (url.startsWith("jdbc:") && !temCredenciais(semJdbc)) return UrlInterpretada(url)

            val uri =
                try {
                    URI(semJdbc)
                } catch (_: URISyntaxException) {
                    throw IllegalArgumentException("DATABASE_URL não é uma URL de PostgreSQL válida")
                }
            require(uri.scheme in ESQUEMAS_POSTGRES && uri.host != null) {
                "DATABASE_URL deve começar com jdbc:postgresql://, postgresql:// ou postgres://"
            }

            val porta = if (uri.port == -1) "" else ":${uri.port}"
            val parametros =
                uri.rawQuery
                    ?.split('&')
                    ?.filter { it.isNotEmpty() && it.substringBefore('=') !in PARAMETROS_SO_DO_LIBPQ }
                    ?.joinToString("&")
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { "?$it" }
                    .orEmpty()
            val credenciais = uri.userInfo?.split(':', limit = 2)
            return UrlInterpretada(
                url = "jdbc:postgresql://${uri.host}$porta${uri.rawPath.orEmpty()}$parametros",
                usuario = credenciais?.getOrNull(0)?.takeIf { it.isNotEmpty() },
                senha = credenciais?.getOrNull(1),
            )
        }

        private fun temCredenciais(url: String) = url.substringAfter("://").substringBefore('/').contains('@')
    }

    private data class UrlInterpretada(
        val url: String,
        val usuario: String? = null,
        val senha: String? = null,
    )
}
