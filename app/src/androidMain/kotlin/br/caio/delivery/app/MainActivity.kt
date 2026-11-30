package br.caio.delivery.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import br.caio.delivery.app.data.createCatalogStore
import java.io.File

private var cachedStore: DataStore<Preferences>? = null

private fun catalogStore(context: Context) =
    cachedStore ?: createCatalogStore(File(context.filesDir, "catalog.preferences_pb").path).also { cachedStore = it }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            DeliveryApp(catalogStore(applicationContext))
        }
    }
}
