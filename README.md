# Delivery KMP

[![CI](https://github.com/ctrindadedev/delivery-kmp/actions/workflows/ci.yml/badge.svg?branch=master)](https://github.com/ctrindadedev/delivery-kmp/actions/workflows/ci.yml)
[![Licença: MIT](https://img.shields.io/badge/licen%C3%A7a-MIT-blue.svg)](LICENSE)

Plataforma de delivery onde restaurantes cadastram seus cardápios e clientes os
consultam pelo aplicativo. Tem uma API REST em Kotlin com Ktor e PostgreSQL, um
microsserviço em Go que mantém em memória os cardápios mais lidos e um aplicativo
Compose Multiplatform para Android e desktop.

Desenvolvido nas disciplinas DIM0547, Desenvolvimento de Sistemas Web II, e DIM0524,
Sistemas para Dispositivos Móveis, da UFRN.

## Equipe

| Integrante | Matrícula | Papel |
|---|---|---|
| Iury Fredson Germano Miranda | 20240050336 | Desenvolvedor Full Stack |
| Caio de Medeiros Trindade | 20230045477 | Desenvolvedor Full Stack |

**Coorte de apresentação:** Coorte B, com apresentações online pelo Google Meet.

## Arquitetura

```mermaid
flowchart LR
    app["Aplicativo<br/>Android e desktop"]
    cliente["Cliente HTTP<br/>curl, Swagger UI"]
    api["API Ktor<br/>(Kotlin)"]
    db[("PostgreSQL")]
    go["catalogo (Go)<br/>cache em memória<br/>TTL + LRU"]

    app -- "REST / JSON" --> api
    cliente -- "REST / JSON" --> api
    api -- "Exposed + Flyway<br/>fonte da verdade" --> db
    api -. "gRPC, prazo de 300 ms<br/>opcional" .-> go
```

A API é a única dona dos dados: só ela acessa o PostgreSQL. O serviço `catalogo`, em
Go, não tem banco. Ele guarda em memória o cardápio inteiro de cada restaurante e
recebe esses dados da própria API, num padrão **cache-aside**:

```mermaid
sequenceDiagram
    participant C as Cliente
    participant A as API Ktor
    participant G as catalogo (Go)
    participant P as PostgreSQL

    C->>A: GET /restaurantes/{id}/itens
    A->>G: ObterCardapio(id)
    alt acerto
        G-->>A: cardápio
    else falta, Go fora do ar ou prazo estourado
        G--xA: NOT_FOUND / UNAVAILABLE / DEADLINE_EXCEEDED
        A->>P: SELECT itens do restaurante
        P-->>A: itens
        A-)G: GuardarCardapio(id, itens) em segundo plano
    end
    A-->>C: 200, página do cardápio

    C->>A: POST, PUT ou DELETE de item
    A->>P: grava
    A->>G: InvalidarCardapio(id)
    A-->>C: resposta
```

- **O cache nunca é obrigatório.** Toda chamada ao Go tem prazo (300 ms por padrão).
  Se ele estiver fora do ar ou lento, a API lê do banco e responde normalmente. Sem a
  variável `CATALOGO_ENDERECO`, a API nem tenta usar o cache.
- **Invalidação na escrita, TTL como rede de segurança.** Criar, alterar ou remover um
  item, ou remover o restaurante, apaga o cardápio do cache. Se essa chamada se perder,
  a entrada expira sozinha (5 minutos por padrão).
- **Memória limitada.** O Go guarda no máximo 1000 cardápios e descarta os menos usados
  (LRU).
- **O contrato** está em [`protos/delivery/catalogo/v1/catalogo.proto`](protos/delivery/catalogo/v1/catalogo.proto)
  e é verificado com Buf.
- **O domínio** (restaurantes, itens, preços e validações) fica no módulo Kotlin
  Multiplatform `shared/`, usado pela API e pelo aplicativo.

Por que um serviço separado em vez de um cache dentro da API, e as alternativas
consideradas, estão no [ADR-0002](docs/decisoes/0002-cache-de-cardapios-em-go.md).

## Como rodar

Só é preciso ter **Docker** (com o Docker Compose). Na raiz do repositório:

```sh
cp .env.example .env
docker compose up --build
```

Sobem três contêineres: `postgres`, `catalogo` e `api`. As imagens da API e do Go são
compiladas dentro do Docker, sem precisar de JDK nem de Go na máquina. A primeira
subida baixa as dependências e leva alguns minutos; as seguintes usam o cache do
Docker. Quando `docker compose ps` mostrar os três como `healthy`:

```sh
curl http://localhost:8080/health
# {"status":"ok"}
```

A Swagger UI fica em <http://localhost:8080/swagger>.

Para rodar em segundo plano, use `docker compose up -d --build`; para derrubar mantendo
os dados do banco, `docker compose down` (com o [mise](https://mise.jdx.dev),
`mise run up` e `mise run down`).

Se a porta `5432`, `8080` ou `50051` já estiver em uso, troque a porta do host no
`.env` (`POSTGRES_PORT`, `API_PORT`, `CATALOGO_PORTA_HOST`). Os contêineres continuam
se falando pela rede interna do Docker.

## No ar

A API está publicada no Render, com o banco no Neon:
<https://delivery-api-uuy2.onrender.com> ([`/health`](https://delivery-api-uuy2.onrender.com/health),
[Swagger UI](https://delivery-api-uuy2.onrender.com/swagger)).

O plano gratuito do Render hiberna o serviço depois de 15 minutos sem acesso. A
primeira requisição depois disso espera a API subir de novo, o que leva perto de
2 minutos; as seguintes respondem normalmente.

Em produção só a API é publicada, sem o serviço Go: a API roda sem
`CATALOGO_ENDERECO` e lê os cardápios direto do banco. As migrações rodam na subida
da API. A configuração está em [`render.yaml`](render.yaml), e o porquê de cada
escolha, no [ADR-0003](docs/decisoes/0003-implantacao.md).

O workflow [Implantação](https://github.com/ctrindadedev/delivery-kmp/actions/workflows/implantacao.yml), disparado à mão,
confere `/health`, `/openapi.json`, `/swagger` e `GET /restaurantes` na URL pública.

## Exemplos

Com o ambiente no ar, crie um restaurante e guarde o `id` da resposta:

```sh
curl -i -X POST http://localhost:8080/restaurantes \
  -H 'Content-Type: application/json' \
  -d '{"nome":"Cantina da Nonna"}'
```

```http
HTTP/1.1 201 Created
Location: /restaurantes/b634dbc5-2d0e-40c8-b8a1-12ddc8a7ac56
Content-Type: application/json

{
    "id": "b634dbc5-2d0e-40c8-b8a1-12ddc8a7ac56",
    "nome": "Cantina da Nonna"
}
```

Adicione um item ao cardápio (o preço vai em centavos):

```sh
ID=<id do restaurante>
curl -X POST http://localhost:8080/restaurantes/$ID/itens \
  -H 'Content-Type: application/json' \
  -d '{"nome":"Lasanha à bolonhesa","descricao":"Massa fresca","precoCentavos":4500}'
```

Leia o cardápio duas vezes. A primeira leitura vai ao PostgreSQL e guarda o cardápio
no Go; a segunda já vem do cache:

```sh
curl "http://localhost:8080/restaurantes/$ID/itens?pagina=1&tamanho=20"
curl "http://localhost:8080/restaurantes/$ID/itens?pagina=1&tamanho=20"
```

```json
{
    "itens": [
        {
            "id": "bc7e1929-eddc-44e1-ad21-c6c6107978a2",
            "nome": "Lasanha à bolonhesa",
            "descricao": "Massa fresca",
            "precoCentavos": 4500,
            "precoFormatado": "R$ 45,00",
            "disponivel": true
        }
    ],
    "pagina": 1,
    "tamanho": 20,
    "total": 1
}
```

Para ver o que está no cache, consulte o serviço Go direto com o
[grpcurl](https://github.com/fullstorydev/grpcurl). O servidor tem reflection, então
não é preciso passar o `.proto`:

```sh
grpcurl -plaintext localhost:50051 list
grpcurl -plaintext -d "{\"restaurante_id\":\"$ID\"}" \
  localhost:50051 delivery.catalogo.v1.CatalogoService/ObterCardapio
```

```json
{
  "cardapio": {
    "restauranteId": "b634dbc5-2d0e-40c8-b8a1-12ddc8a7ac56",
    "itens": [
      {
        "id": "bc7e1929-eddc-44e1-ad21-c6c6107978a2",
        "nome": "Lasanha à bolonhesa",
        "descricao": "Massa fresca",
        "precoCentavos": "4500",
        "disponivel": true
      }
    ],
    "guardadoEm": "2026-11-29T23:53:00.219498630Z"
  }
}
```

O `precoCentavos` vem como texto porque o JSON do protobuf representa `int64` assim.
Depois de um `PUT` ou `DELETE` no item, a mesma consulta devolve `NotFound`, porque a
API invalidou o cache.

Para ver o fallback, derrube o Go e leia de novo. A API continua respondendo `200`,
agora lendo do banco (um pouco mais devagar, porque espera o prazo de 300 ms):

```sh
docker compose stop catalogo
curl "http://localhost:8080/restaurantes/$ID/itens"
docker compose start catalogo
```

Erros seguem o formato *problem details* (RFC 9457). Um preço inválido, por exemplo:

```sh
curl -X POST http://localhost:8080/restaurantes/$ID/itens \
  -H 'Content-Type: application/json' -d '{"nome":"Água","precoCentavos":0}'
```

```json
{
    "type": "/problemas/entrada-invalida",
    "title": "Entrada inválida",
    "status": 400,
    "detail": "A requisição tem campos inválidos",
    "instance": "/restaurantes/b634dbc5-2d0e-40c8-b8a1-12ddc8a7ac56/itens",
    "erros": [
        {
            "campo": "precoCentavos",
            "mensagem": "deve ser maior que zero"
        }
    ]
}
```

## Como testar

Com o [mise](https://mise.jdx.dev) instalado (ele instala JDK 21, Go e Buf nas versões
do projeto):

```sh
mise install
mise run test     # testes do domínio, da API, do aplicativo desktop e do Go
mise run proto    # buf lint e geração do código Go a partir do .proto
```

Os testes da API usam Testcontainers para subir um PostgreSQL real, então precisam do
Docker ativo. Os do cliente gRPC sobem um servidor em processo e não dependem do Go.

Sem o mise:

```sh
./gradlew :shared:allTests :api:test :app:desktopTest
./gradlew ktlintCheck detekt :shared:detektMetadataMain
cd services/catalogo && go test -race ./...
cd protos && buf lint && buf format -d --exit-code
```

O CI (GitHub Actions) roda em todo push e PR, em cinco jobs paralelos:

| Job | O que confere |
|---|---|
| Kotlin | ktlint, detekt, testes do domínio e da API (com Testcontainers e o cliente gRPC) |
| Aplicativo | lint do Android, testes de interface no desktop, APK e JAR |
| Go | `gofmt`, `go vet`, `go test -race` e build do catálogo |
| Contrato (Buf) | `buf lint` e formatação; nos PRs, `buf breaking` contra a `master`; e se `services/catalogo/gen` está em dia com o `.proto` |
| Imagens Docker | `docker compose build` da API e do catálogo |

O pipeline publica o APK Android e o JAR executável de desktop na seção
**Artifacts** de cada execução.

## Documentação

- API (Swagger UI): <http://localhost:8080/swagger>, com a especificação OpenAPI em
  <http://localhost:8080/openapi.json>
- API publicada: [Swagger UI](https://delivery-api-uuy2.onrender.com/swagger) e
  [`/openapi.json`](https://delivery-api-uuy2.onrender.com/openapi.json) (o primeiro
  acesso pode levar perto de 2 minutos, veja [No ar](#no-ar))
- Decisões de arquitetura: [`docs/decisoes/`](docs/decisoes)
  - [ADR-0001: monorepo com o domínio em Kotlin Multiplatform](docs/decisoes/0001-estrutura-monorepo.md)
  - [ADR-0002: cache de cardápios num microsserviço Go](docs/decisoes/0002-cache-de-cardapios-em-go.md)
  - [ADR-0003: implantação da API no Render com o banco no Neon](docs/decisoes/0003-implantacao.md)
- Proposta e escopo do MVP: [`docs/proposta.md`](docs/proposta.md)
- Uso de IA no projeto: [`docs/uso-de-ia.md`](docs/uso-de-ia.md)
- [Arquitetura do aplicativo](docs/arquitetura.md), com as camadas, o fluxo de dados e o cache offline.
- Backlog: [GitHub Projects](https://github.com/users/IuryFredson/projects/2)
- Vídeo da Sprint 2 (entrega final): [YouTube](https://youtu.be/zWh0AkI4rik)
- Licença: [MIT](LICENSE)

### Rotas da API

| Método | Rota | Uso |
|---|---|---|
| `GET` | `/health` | Verifica se a API está no ar |
| `GET` | `/restaurantes?nome=&pagina=&tamanho=` | Lista restaurantes, com filtro por nome e paginação (até 100 por página) |
| `POST` | `/restaurantes` | Cadastra um restaurante |
| `GET`, `PUT`, `DELETE` | `/restaurantes/{id}` | Busca, atualiza e remove um restaurante |
| `GET`, `POST` | `/restaurantes/{id}/itens` | Lista e adiciona itens do cardápio |
| `GET`, `PUT`, `DELETE` | `/restaurantes/{id}/itens/{itemId}` | Busca, atualiza e remove um item |

Os erros usam o tipo de conteúdo `application/problem+json`. Erros de validação trazem
a lista `erros`, com o campo e a mensagem. A especificação OpenAPI documenta, para cada
rota, as respostas de sucesso e todos os erros possíveis (`400`, `404`, `409`, `415` e
`500`), com exemplos de corpo.

## Tecnologias

- Kotlin 2.0.21 e Kotlin Multiplatform
- Ktor 3.0.3, Exposed, Flyway e PostgreSQL 16
- Go 1.26, gRPC e Protocol Buffers (Buf)
- Compose Multiplatform 1.7.3 e Android Gradle Plugin 8.7.3
- Java 21
- Docker, Docker Compose e GitHub Actions

## Estrutura do repositório

```text
delivery-kmp/
├── app/                 Aplicativo Compose para Android e desktop
├── api/                 API REST em Kotlin com Ktor
├── shared/              Domínio em Kotlin Multiplatform
├── services/catalogo/   Cache de cardápios em Go (servidor gRPC)
├── protos/              Contrato Protocol Buffers entre a API e o Go
├── docs/                Proposta e decisões de arquitetura
├── config/              Configuração do detekt
├── .github/workflows/   Pipeline de integração contínua
├── docker-compose.yml   PostgreSQL, catálogo Go e API
├── mise.toml            Versões das ferramentas e tarefas locais
└── settings.gradle.kts  Módulos do projeto Gradle
```

## Desenvolvimento

Para rodar só com Docker, a seção [Como rodar](#como-rodar) basta. Para desenvolver:

- JDK 21
- Go 1.26
- Buf 1.75 (para mexer no contrato `.proto`)
- Docker (PostgreSQL local e Testcontainers)
- Android Studio com Android SDK 34, para o aplicativo Android
- [mise](https://mise.jdx.dev) (opcional), que instala as três primeiras com `mise install`

No Windows, o Java 21 incluído no Android Studio pode ser ativado no PowerShell:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
java --version
```

### Executar a API fora do Docker

Com o PostgreSQL ativo (`docker compose up -d postgres`):

```sh
./gradlew :api:run
```

Para usar o cache, suba também o Go (`docker compose up -d catalogo`) e defina
`CATALOGO_ENDERECO=localhost:50051` antes de rodar a API.

A API lê a configuração do ambiente:

| Variável | Uso | Padrão |
|---|---|---|
| `DATABASE_URL` | URL do PostgreSQL: JDBC (`jdbc:postgresql://host/banco`) ou a connection string do provedor (`postgresql://usuario:senha@host/banco`), da qual a API tira usuário e senha | `jdbc:postgresql://localhost:5432/delivery` |
| `DATABASE_USER` | Usuário do banco; se definido, vale mais que o da URL | `delivery` |
| `DATABASE_PASSWORD` | Senha do banco; se definida, vale mais que a da URL | `delivery` |
| `PORT` | Porta HTTP da API | `8080` |
| `CATALOGO_ENDERECO` | Endereço gRPC do cache de cardápios em Go (ex.: `localhost:50051`); sem ele, a API roda sem cache | não definido |
| `CATALOGO_PRAZO_MS` | Prazo de cada chamada ao cache, em milissegundos | `300` |

Em produção, `DATABASE_URL`, `DATABASE_USER` e `DATABASE_PASSWORD` vêm das variáveis
secretas do serviço no Render, nunca do repositório (veja o
[ADR-0003](docs/decisoes/0003-implantacao.md)).

O `docker compose` lê do `.env`:

| Variável | Uso | Padrão |
|---|---|---|
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | Banco, usuário e senha criados no PostgreSQL e repassados à API | `delivery` |
| `POSTGRES_PORT` | Porta do PostgreSQL no host | `5432` |
| `API_PORT` | Porta da API no host | `8080` |
| `CATALOGO_PORTA_HOST` | Porta gRPC do catálogo no host (para usar o `grpcurl`) | `50051` |
| `CATALOGO_TTL` | Tempo de vida de um cardápio no cache | `5m` |
| `CATALOGO_CAPACIDADE` | Máximo de cardápios em memória | `1000` |
| `CATALOGO_PRAZO_MS` | Prazo de cada chamada da API ao cache | `300` |

### Migrações

O esquema do banco vem só das migrações versionadas em
`api/src/main/resources/db/migration`, aplicadas pelo Flyway na subida da API.
Uma migração já aplicada nunca é editada: cada mudança de esquema é um novo
arquivo `V<n>__descricao.sql`.

### Executar o serviço Go fora do Docker

```sh
cd services/catalogo
go run ./cmd/server
```

O serviço sobe um servidor gRPC (`delivery.catalogo.v1.CatalogoService`) com
health check (`grpc.health.v1`) e reflection. Configuração por ambiente:

| Variável | Padrão | Uso |
|---|---|---|
| `CATALOGO_PORTA` | `50051` | Porta do servidor gRPC |
| `CATALOGO_TTL` | `5m` | Tempo de vida de um cardápio no cache |
| `CATALOGO_CAPACIDADE` | `1000` | Máximo de cardápios em memória (despejo LRU) |

`catalogo -healthcheck` consulta o health check do servidor local e sai com código 0
se ele estiver `SERVING`. É o que o Docker usa, porque a imagem final (distroless) não
tem shell nem outras ferramentas.

Depois de mudar o `.proto`, rode `mise run proto` (ou `cd protos && buf generate`) e
commite o código gerado em `services/catalogo/gen`. O CI falha se ele estiver
desatualizado.

### Build

```sh
./gradlew build
./gradlew :app:assembleDebug :app:packageUberJarForCurrentOS
cd services/catalogo && go build ./...
```

Com o mise, `mise run build` builda os dois stacks. No Windows, use `.\gradlew.bat` no
lugar de `./gradlew`.

## Aplicativo

### Conectar à API

Antes de abrir o app, suba o ambiente conforme [Como rodar](#como-rodar). O app carrega
os restaurantes e cardápios da API. Se o banco estiver vazio, cadastre o primeiro
restaurante pelo app ou pela Swagger UI.

- Desktop: usa `http://localhost:8080`. Defina a variável de ambiente
  `DELIVERY_API_URL` para usar outro endereço.
- Emulador Android: usa `http://10.0.2.2:8080` para acessar a máquina host.
  Para escolher outro endereço, passe a propriedade Gradle `deliveryApiUrl`
  ao compilar ou instalar. Builds de produção devem usar HTTPS.
- API pública: passe `-PdeliveryApiUrl=https://delivery-api-uuy2.onrender.com`
  (Android) ou defina `DELIVERY_API_URL` com o mesmo endereço (desktop) para usar
  a [API no ar](#no-ar) sem subir nada localmente. O APK da
  [release da Sprint 2](https://github.com/ctrindadedev/delivery-kmp/releases/tag/sprint-2-mobile)
  já vem configurado assim.

Exemplo com um dispositivo Android conectado por USB:

```powershell
adb reverse tcp:8080 tcp:8080
.\gradlew.bat :app:installDebug "-PdeliveryApiUrl=http://127.0.0.1:8080"
```

### Executar no desktop

```sh
./gradlew :app:run
```

### Executar no Android

1. Abra a raiz do repositório no Android Studio.
2. Aguarde a sincronização do Gradle.
3. Inicie um emulador com API 24 ou superior.
4. Selecione a configuração do módulo `app`.
5. Execute o aplicativo.

Com um emulador ou dispositivo conectado, também é possível instalar o build de
depuração com `./gradlew :app:installDebug`.

Para abrir um restaurante pelo deep link, substitua `<id>` pelo UUID que a API retorna:

```sh
adb shell am start -W -a android.intent.action.VIEW -d "delivery://restaurantes/<id>" br.caio.delivery
```

### Acessibilidade

A interface identifica os títulos como cabeçalhos para facilitar a navegação por
leitores de tela. Os cartões de restaurante são anunciados como botões com a ação
de abrir o cardápio e preservam uma área interativa mínima de 48 dp. O campo de
busca mantém um rótulo textual visível.

Em 16/10/2026, o fluxo principal foi percorrido manualmente com o TalkBack no
Android. A busca, os cartões, a tela de detalhes, os formulários e suas ações
foram anunciados e puderam ser acionados pelo leitor de tela.

## Referência

Projeto de referência da disciplina:
[github.com/fmarquesfilho/musi](https://github.com/fmarquesfilho/musi).

## Licença

Distribuído sob a licença [MIT](LICENSE).
