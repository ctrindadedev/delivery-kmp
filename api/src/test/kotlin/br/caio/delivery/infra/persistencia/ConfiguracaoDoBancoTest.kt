package br.caio.delivery.infra.persistencia

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class ConfiguracaoDoBancoTest {
    @Test
    fun `le a conexao das variaveis de ambiente`() {
        val ambiente =
            mapOf(
                "DATABASE_URL" to "jdbc:postgresql://banco:5432/outro",
                "DATABASE_USER" to "usuario",
                "DATABASE_PASSWORD" to "segredo",
            )

        val configuracao = ConfiguracaoDoBanco.doAmbiente(ambiente::get)

        assertEquals(ConfiguracaoDoBanco("jdbc:postgresql://banco:5432/outro", "usuario", "segredo"), configuracao)
    }

    @Test
    fun `usa o banco de desenvolvimento quando o ambiente nao define nada`() {
        val configuracao = ConfiguracaoDoBanco.doAmbiente { null }

        assertEquals("jdbc:postgresql://localhost:5432/delivery", configuracao.url)
        assertEquals("delivery", configuracao.usuario)
    }

    @Test
    fun `aceita a connection string do Neon como ela vem`() {
        val ambiente =
            mapOf(
                "DATABASE_URL" to
                    "postgresql://dono:npg_segredo@ep-x.us-east-1.aws.neon.tech/banco?sslmode=require&channel_binding=require",
            )

        val configuracao = ConfiguracaoDoBanco.doAmbiente(ambiente::get)

        assertEquals(
            ConfiguracaoDoBanco("jdbc:postgresql://ep-x.us-east-1.aws.neon.tech/banco?sslmode=require", "dono", "npg_segredo"),
            configuracao,
        )
    }

    @Test
    fun `tira as credenciais de uma URL JDBC e mantem a porta`() {
        val ambiente = mapOf("DATABASE_URL" to "jdbc:postgresql://dono:segredo@banco:6543/db?channel_binding=require")

        val configuracao = ConfiguracaoDoBanco.doAmbiente(ambiente::get)

        assertEquals(ConfiguracaoDoBanco("jdbc:postgresql://banco:6543/db", "dono", "segredo"), configuracao)
    }

    @Test
    fun `aceita o esquema postgres curto`() {
        val configuracao = ConfiguracaoDoBanco.doAmbiente(mapOf("DATABASE_URL" to "postgres://dono:segredo@banco/db")::get)

        assertEquals(ConfiguracaoDoBanco("jdbc:postgresql://banco/db", "dono", "segredo"), configuracao)
    }

    @Test
    fun `variaveis explicitas valem mais que as credenciais da URL`() {
        val ambiente =
            mapOf(
                "DATABASE_URL" to "postgresql://antigo:senha_antiga@banco/db",
                "DATABASE_USER" to "novo",
                "DATABASE_PASSWORD" to "senha_nova",
            )

        val configuracao = ConfiguracaoDoBanco.doAmbiente(ambiente::get)

        assertEquals(ConfiguracaoDoBanco("jdbc:postgresql://banco/db", "novo", "senha_nova"), configuracao)
    }

    @Test
    fun `URL invalida falha sem mostrar a senha`() {
        val ambiente = mapOf("DATABASE_URL" to "mysql://dono:segredo@banco/db")

        val erro = assertThrows<IllegalArgumentException> { ConfiguracaoDoBanco.doAmbiente(ambiente::get) }

        assertFalse(erro.message.orEmpty().contains("segredo"))
    }

    @Test
    fun `nao expoe a senha no toString`() {
        val configuracao = ConfiguracaoDoBanco("jdbc:postgresql://banco/db", "usuario", "segredo")

        assertFalse(configuracao.toString().contains("segredo"))
    }
}
