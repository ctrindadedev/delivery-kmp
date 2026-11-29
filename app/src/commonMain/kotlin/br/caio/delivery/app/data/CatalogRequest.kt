package br.caio.delivery.app.data

import br.caio.delivery.app.domain.CatalogFailure
import br.caio.delivery.app.domain.CatalogFailureKind
import io.ktor.client.call.NoTransformationFoundException
import io.ktor.client.plugins.ResponseException
import io.ktor.serialization.ContentConvertException
import kotlinx.io.IOException

internal suspend fun <T> catalogRequest(action: suspend () -> T): T =
    try {
        action()
    } catch (failure: IOException) {
        throw CatalogFailure(CatalogFailureKind.NoConnection, failure)
    } catch (failure: ResponseException) {
        throw CatalogFailure(CatalogFailureKind.InvalidResponse, failure)
    } catch (failure: NoTransformationFoundException) {
        throw CatalogFailure(CatalogFailureKind.InvalidResponse, failure)
    } catch (failure: ContentConvertException) {
        throw CatalogFailure(CatalogFailureKind.InvalidResponse, failure)
    } catch (failure: IllegalArgumentException) {
        throw CatalogFailure(CatalogFailureKind.InvalidResponse, failure)
    }
