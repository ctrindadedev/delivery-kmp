package br.caio.delivery.app.domain

enum class CatalogFailureKind {
    NoConnection,
    InvalidResponse,
}

class CatalogFailure(
    val kind: CatalogFailureKind,
    cause: Throwable,
) : Exception(cause)
