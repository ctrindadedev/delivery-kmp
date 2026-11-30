package br.caio.delivery.infra.grpc

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.time.Duration.Companion.milliseconds

class ConfiguracaoDoCatalogoTest {
    @Test
    fun `sem endereco o cache fica desligado`() {
        assertNull(ConfiguracaoDoCatalogo.doAmbiente { null })
        assertNull(ConfiguracaoDoCatalogo.doAmbiente { if (it == "CATALOGO_ENDERECO") "  " else null })
    }

    @Test
    fun `endereco sem prazo usa 300ms`() {
        val config = ConfiguracaoDoCatalogo.doAmbiente { if (it == "CATALOGO_ENDERECO") "catalogo:50051" else null }

        assertEquals(ConfiguracaoDoCatalogo("catalogo:50051", 300.milliseconds), config)
    }

    @Test
    fun `prazo vem do ambiente e valor invalido derruba a partida`() {
        val ambiente = mapOf("CATALOGO_ENDERECO" to "catalogo:50051", "CATALOGO_PRAZO_MS" to "150")
        assertEquals(150.milliseconds, ConfiguracaoDoCatalogo.doAmbiente(ambiente::get)?.prazo)

        val invalido = ambiente + ("CATALOGO_PRAZO_MS" to "rapido")
        assertThrows<IllegalArgumentException> { ConfiguracaoDoCatalogo.doAmbiente(invalido::get) }
    }
}
