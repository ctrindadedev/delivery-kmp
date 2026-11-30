# Arquitetura do aplicativo Delivery KMP

O aplicativo usa as mesmas telas Compose no Android e no desktop. A API REST de Web II é a fonte dos restaurantes e cardápios. O app consulta a API por HTTP e mantém uma cópia local para consulta quando a API não pode ser alcançada.

```mermaid
flowchart LR
    subgraph P[Apresentação]
        Tela[Telas Compose]
        VM[ViewModels e StateFlow]
        Tela -->|Eventos| VM
        VM -->|Estado imutável| Tela
    end
    subgraph D[Domínio]
        Contrato[RestaurantRepository]
        Entidades[Restaurantes e itens]
    end
    subgraph Dados[Dados]
        Cache[CachedRestaurantRepository]
        Remoto[RemoteRestaurantRepository e Ktor Client]
        Local[DataStore]
    end
    VM --> Contrato
    Cache -. implementa .-> Contrato
    Contrato --> Entidades
    Cache --> Remoto
    Cache --> Local
    Remoto -->|HTTP e JSON| API[API de Web II]
```

## Estado e fluxo de dados

1. O ViewModel recebe a interface do repositório pelo construtor. A configuração em `DeliveryApp` liga o cliente HTTP, o cache e o ViewModel.
2. Na consulta online, o Ktor Client busca as páginas de restaurantes e itens. A camada de dados converte os DTOs em entidades do domínio e grava uma cópia da lista completa.
3. O ViewModel expõe um `StateFlow` imutável. As telas o observam com `collectAsStateWithLifecycle` e enviam os eventos de busca, tentativa e edição de volta aos ViewModels.
4. Na falta de conexão, o repositório tenta ler a última cópia. A tela informa quando está exibindo dados guardados. Uma resposta inválida da API aparece como erro próprio.

A busca e a seleção são estados de tela, enquanto os rascunhos dos formulários usam `SavedStateHandle`. O ViewModel mantém as regras de apresentação e permite comparar os estados em testes sem janela ou rede. Guardar todo esse estado em `remember` deixaria o fluxo preso aos componentes Compose e dificultaria testar recarga e falhas.

## Dependências

As dependências são ligadas à mão em `DeliveryApp`: o cliente HTTP, o repositório remoto, o cache em DataStore e o `CachedRestaurantRepository` que os combina. A API usa Koin, mas no app são quatro objetos montados num único lugar, e um contêiner de injeção acrescentaria configuração sem resolver nenhum problema. Como o `RestaurantListViewModel` recebe a interface `RestaurantRepository` pelo construtor, os testes passam um repositório falso direto, sem rede e sem DataStore. Os ViewModels dos formulários só recebem o `SavedStateHandle` e o rascunho inicial. Se o número de telas e repositórios crescer, o mesmo construtor permite adotar o Koin sem mudar os ViewModels.

## Persistência

O DataStore guarda o catálogo completo como JSON em uma única preferência por URL da API. É suficiente para ler e substituir uma cópia pequena e evita um banco relacional só para a consulta offline. Android grava na pasta privada do aplicativo e desktop grava em `~/.delivery-kmp`. Cada plataforma mantém uma instância do DataStore por arquivo.

Os cadastros e as edições são enviados à API. Um envio que falha mantém o rascunho e exibe a mensagem de erro. Escritas offline não são enfileiradas. Quando a API confirma uma alteração, o app atualiza o catálogo exibido e a cópia local existente.

## Conferência local

A configuração das plataformas está no [README](../README.md#conectar-à-api). Na raiz do projeto, rode `./gradlew :app:desktopTest :app:assembleDebug` ou `.\gradlew.bat :app:desktopTest :app:assembleDebug` no Windows.

Com a API ativa, cadastre um restaurante e um item e confira se o cardápio carrega. Feche o app, pare a API e reabra o app. O catálogo salvo deve aparecer com o aviso de falta de conexão. Suba a API e pressione **Tentar novamente** para voltar aos dados online. Em uma instalação sem catálogo salvo, parar a API deve mostrar a mensagem de erro e a opção de tentar novamente.
