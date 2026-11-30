package br.caio.delivery.app

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import br.caio.delivery.app.data.createCatalogStore
import java.io.File

private const val MINIMUM_WINDOW_WIDTH = 420
private const val MINIMUM_WINDOW_HEIGHT = 640

private val catalogStore by lazy {
    val directory = File(System.getProperty("user.home"), ".delivery-kmp")
    createCatalogStore(File(directory, "catalog.preferences_pb").path)
}

fun main() =
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "Delivery — Restaurantes",
        ) {
            window.minimumSize = java.awt.Dimension(MINIMUM_WINDOW_WIDTH, MINIMUM_WINDOW_HEIGHT)
            DeliveryApp(catalogStore)
        }
    }
