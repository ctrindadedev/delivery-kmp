package br.caio.delivery.app.presentation

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.caio.delivery.app.data.InMemoryRestaurantRepository
import br.caio.delivery.app.domain.CatalogFailureKind
import br.caio.delivery.dominio.Dinheiro
import br.caio.delivery.dominio.MenuItem
import br.caio.delivery.dominio.MenuItemId
import br.caio.delivery.dominio.Restaurant
import br.caio.delivery.dominio.RestaurantId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class CatalogScreensTest {
    @Test
    fun loadingIndicatorHasAnAccessibilityDescription() =
        runComposeUiTest {
            setContent {
                MaterialTheme { RestaurantListScreen(RestaurantListUiState(), listActions()) }
            }

            onNodeWithContentDescription("Carregando restaurantes").assertIsDisplayed()
        }

    @Test
    fun emptyCatalogInvitesTheUserToCreateARestaurant() =
        runComposeUiTest {
            setContent {
                MaterialTheme {
                    RestaurantListScreen(RestaurantListUiState(status = RestaurantListStatus.Empty), listActions())
                }
            }

            onNodeWithText("Cadastre um restaurante para começar.").assertIsDisplayed()
            onNodeWithText("Cadastrar restaurante").assertIsEnabled()
        }

    @Test
    fun connectionFailureShowsAMessageAndAllowsRetry() =
        runComposeUiTest {
            var retries = 0
            val state = RestaurantListUiState(status = RestaurantListStatus.Error(CatalogFailureKind.NoConnection))
            setContent {
                MaterialTheme { RestaurantListScreen(state, listActions { retries++ }) }
            }

            onNodeWithText("Sem conexão com o servidor.", substring = true).assertIsDisplayed()
            onNodeWithText("Tentar novamente").performClick()
            runOnIdle { assertEquals(1, retries) }
        }

    @Test
    fun offlineCatalogShowsLastSavedRestaurantsAndOfflineNotice() =
        runComposeUiTest {
            val restaurant = Restaurant(RestaurantId.novo(), "Bistrô do Porto")
            val state =
                RestaurantListUiState(
                    restaurants = listOf(restaurant),
                    status = RestaurantListStatus.Success,
                    offline = true,
                )
            setContent {
                MaterialTheme { RestaurantListScreen(state, listActions()) }
            }

            onNodeWithText("Sem conexão. Mostrando o último catálogo salvo.").assertIsDisplayed()
            onNodeWithText(restaurant.nome).assertIsDisplayed()
        }

    @Test
    fun restaurantFormBlocksBlankNameAndSendsValidName() =
        runComposeUiTest {
            val form = RestaurantFormViewModel(SavedStateHandle(), "", true, false)
            var savedName: String? = null
            setContent {
                val state by form.uiState.collectAsState()
                MaterialTheme {
                    RestaurantFormScreen(
                        state,
                        RestaurantFormActions(form::updateName, { savedName = form.nameToSave() }, {}),
                    )
                }
            }

            onNodeWithText("Cadastrar").assertIsNotEnabled()
            onNode(hasSetTextAction() and hasText("Nome do restaurante")).performTextInput("Bistrô da Praia")
            onNodeWithText("Cadastrar").assertIsEnabled().performClick()
            runOnIdle { assertEquals("Bistrô da Praia", savedName) }
        }

    @Test
    fun itemFormRequiresValidPriceBeforeSaving() =
        runComposeUiTest {
            val form = MenuItemFormViewModel(SavedStateHandle(), MenuItemDraft(name = "Suco"), true, false)
            var savedPrice: String? = null
            setContent {
                val state by form.uiState.collectAsState()
                MaterialTheme {
                    MenuItemFormScreen(
                        state,
                        MenuItemFormActions(
                            onNameChange = form::updateName,
                            onDescriptionChange = form::updateDescription,
                            onPriceChange = form::updatePrice,
                            onAvailableChange = form::updateAvailability,
                            onSubmit = { savedPrice = form.draftToSave()?.price },
                            onBack = {},
                        ),
                    )
                }
            }

            onNodeWithText("Adicionar").assertIsNotEnabled()
            onNode(hasSetTextAction() and hasText("Preço")).performTextInput("8,50")
            onNodeWithText("Adicionar").assertIsEnabled().performClick()
            runOnIdle { assertEquals("8,50", savedPrice) }
        }

    @Test
    fun restaurantCardOpensMenuAndBackReturnsToList() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            runComposeUiTest {
                val item = MenuItem(MenuItemId.novo(), "Suco de caju", "", Dinheiro(850))
                val restaurant = Restaurant(RestaurantId.novo(), "Bistrô do Porto", listOf(item))
                val model = RestaurantListViewModel(InMemoryRestaurantRepository(listOf(restaurant)))
                setContent {
                    val owner = remember { CatalogTestLifecycleOwner() }
                    CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                        MaterialTheme { Conteudo(listViewModel = model, largo = false) }
                    }
                }

                onNodeWithText(restaurant.nome).performClick()
                onNodeWithText(item.nome).assertIsDisplayed()
                onNodeWithText("Voltar").performClick()
                onNodeWithText("Restaurantes perto de você").assertIsDisplayed()
            }
        } finally {
            Dispatchers.resetMain()
        }
    }
}

private fun listActions(onRetry: () -> Unit = {}) =
    RestaurantListActions(onQueryChange = {}, onRetry = onRetry, onRestaurantClick = {}, onCreateRestaurant = {})

private class CatalogTestLifecycleOwner : LifecycleOwner {
    override val lifecycle =
        LifecycleRegistry.createUnsafe(this).apply {
            currentState = Lifecycle.State.RESUMED
        }
}
