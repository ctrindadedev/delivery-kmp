package br.caio.delivery.app.presentation

import br.caio.delivery.app.domain.CatalogFailureKind

internal fun CatalogFailureKind.loadMessage(): String =
    when (this) {
        CatalogFailureKind.NoConnection -> "Sem conexão com o servidor. Confira a conexão e tente novamente."
        CatalogFailureKind.InvalidResponse -> "O servidor retornou uma resposta inválida. Tente novamente."
    }

internal fun CatalogFailureKind.saveMessage(): String =
    when (this) {
        CatalogFailureKind.NoConnection -> "Sem conexão com o servidor. Seus dados continuam no formulário."
        CatalogFailureKind.InvalidResponse -> "O servidor recusou a solicitação ou retornou uma resposta inválida."
    }
