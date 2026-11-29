# Delivery KMP

[![CI](https://github.com/ctrindadedev/delivery-kmp/actions/workflows/ci.yml/badge.svg?branch=master)](https://github.com/ctrindadedev/delivery-kmp/actions/workflows/ci.yml)

Plataforma de delivery desenvolvida em conjunto nas disciplinas DIM0547,
Desenvolvimento de Sistemas Web II, e DIM0524, Sistemas para Dispositivos Móveis,
da UFRN.

O projeto reúne uma API em Kotlin com Ktor, um serviço de catálogo em Go e um
aplicativo Compose Multiplatform para Android e desktop. O domínio de restaurantes
e cardápios fica em um módulo Kotlin Multiplatform compartilhado entre a API e o
aplicativo.

## Equipe

| Integrante | Matrícula | Papel |
|---|---|---|
| Iury Fredson Germano Miranda | 20240050336 | Desenvolvedor Full Stack |
| Caio de Medeiros Trindade | 20230045477 | Desenvolvedor Full Stack |

**Coorte de apresentação:** Coorte B, com apresentações online pelo Google Meet.

## Planejamento

O backlog está disponível no
[GitHub Projects](https://github.com/users/IuryFredson/projects/2). Cada item
contém história de usuário, critérios de aceitação, prioridade, estimativa e
sprint prevista.

A proposta completa, as decisões técnicas e o escopo do MVP estão em
[`docs/proposta.md`](docs/proposta.md).

## Vídeo da Sprint 0

[Link para o vídeo](https://youtu.be/2rv-AbaRumQ)

## Estado da Sprint 0

Nesta etapa, o repositório contém:

- domínio compartilhado de restaurantes, itens de cardápio, identificadores e
  valores monetários;
- esqueleto da API Ktor com endpoint de verificação em `/health`;
- esqueleto do serviço Go e contrato inicial em Protocol Buffers;
- aplicativo Android e desktop com lista de restaurantes, busca e estado vazio;
- dados locais de exemplo, sem consumo da API nesta sprint;
- verificações de estilo e análise estática com ktlint e detekt;
- pipeline de integração contínua para Kotlin, Android, desktop e Go.

## Tecnologias

- Kotlin 2.0.21
- Kotlin Multiplatform
- Ktor 3.0.3
- Compose Multiplatform 1.7.3
- Android Gradle Plugin 8.7.3
- Java 21
- Go 1.26
- gRPC e Protocol Buffers
- PostgreSQL, Flyway e Exposed

## Estrutura do repositório

```text
delivery-kmp/
├── app/                 Aplicativo Compose para Android e desktop
├── api/                 Serviço HTTP em Kotlin com Ktor
├── shared/              Entidades e regras em Kotlin Multiplatform
├── services/catalogo/   Serviço de catálogo em Go
├── protos/              Contratos Protocol Buffers
├── docs/                Proposta e decisões de arquitetura
├── config/              Configuração das verificações de qualidade
├── .github/workflows/   Pipeline de integração contínua
├── docker-compose.yml   API e PostgreSQL para desenvolvimento local
├── mise.toml            Versões das ferramentas e tarefas locais
└── settings.gradle.kts  Módulos do projeto Gradle
```

## Pré-requisitos

- JDK 21
- Git
- Android Studio com Android SDK 34 para executar o aplicativo Android
- Go 1.26 para compilar o serviço de catálogo
- Docker para iniciar o PostgreSQL local

No Windows, o Java 21 incluído no Android Studio pode ser ativado no PowerShell:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
java --version
```

## Conectar o aplicativo à API

Antes de abrir o app, suba a API e o PostgreSQL conforme a seção de execução
da API. O app carrega os restaurantes e cardápios do banco. Se o banco estiver
vazio, cadastre o primeiro restaurante pelo app ou pela Swagger UI.

- Desktop: usa `http://localhost:8080`. Defina a variável de ambiente
  `DELIVERY_API_URL` para usar outro endereço.
- Emulador Android: usa `http://10.0.2.2:8080` para acessar a máquina host.
  Para escolher outro endereço, passe a propriedade Gradle `deliveryApiUrl`
  ao compilar ou instalar. Builds de produção devem usar HTTPS.

Exemplo com um dispositivo Android conectado por USB:

```powershell
adb reverse tcp:8080 tcp:8080
.\gradlew.bat :app:installDebug "-PdeliveryApiUrl=http://127.0.0.1:8080"
```

## Executar o aplicativo no desktop

Na raiz do repositório:

```powershell
.\gradlew.bat :app:run
```

No Linux ou macOS:

```sh
./gradlew :app:run
```

## Executar o aplicativo no Android

1. Abra a raiz do repositório no Android Studio.
2. Aguarde a sincronização do Gradle.
3. Inicie um emulador com API 24 ou superior.
4. Selecione a configuração do módulo `app`.
5. Execute o aplicativo.

Com um emulador ou dispositivo conectado, também é possível instalar o build de
depuração pelo PowerShell:

```powershell
.\gradlew.bat :app:installDebug
```

Para abrir um restaurante pelo deep link, substitua `<id>` pelo UUID que a API retorna:

```powershell
adb shell am start -W -a android.intent.action.VIEW -d "delivery://restaurantes/<id>" br.caio.delivery
```

## Subir a API, o cache e o banco

Só é preciso ter Docker. Na raiz do repositório:

```sh
cp .env.example .env
docker compose up -d --build
```

O `mise run up` faz o mesmo. Sobem três serviços: `postgres`, `catalogo` (o cache de
cardápios em Go) e `api`. As imagens da API e do Go são compiladas dentro do Docker,
em dois estágios, sem precisar de JDK nem de Go na máquina. A API só inicia depois que
o banco está saudável e aplica as migrações do Flyway na subida. Do catálogo ela só
espera o contêiner iniciar, não ficar saudável: o cache é opcional e a API funciona
sem ele. `docker compose ps` mostra os três serviços como `healthy`. Com o ambiente ativo, acesse
`http://localhost:8080/health`. A resposta esperada é:

```json
{"status":"ok"}
```

Para derrubar o ambiente mantendo os dados do banco, use `mise run down`.

### Variáveis de ambiente

A API lê a conexão com o banco do ambiente. Sem as variáveis, usa o banco de
desenvolvimento do `docker-compose.yml`.

| Variável | Uso | Padrão |
|---|---|---|
| `DATABASE_URL` | URL JDBC do PostgreSQL | `jdbc:postgresql://localhost:5432/delivery` |
| `DATABASE_USER` | Usuário do banco | `delivery` |
| `DATABASE_PASSWORD` | Senha do banco | `delivery` |
| `PORT` | Porta HTTP da API | `8080` |
| `CATALOGO_ENDERECO` | Endereço gRPC do cache de cardápios em Go (ex.: `localhost:50051`); sem ele, a API roda sem cache | não definido |
| `CATALOGO_PRAZO_MS` | Prazo de cada chamada ao cache, em milissegundos | `300` |

O cache é só uma otimização: se o serviço Go estiver fora do ar ou demorar mais que
o prazo, a API lê do banco e responde normalmente.

O `docker compose` aceita também:

| Variável | Uso | Padrão |
|---|---|---|
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | Banco, usuário e senha criados no PostgreSQL e repassados à API | `delivery` |
| `POSTGRES_PORT` | Porta do PostgreSQL no host | `5432` |
| `API_PORT` | Porta da API no host | `8080` |
| `CATALOGO_PORTA_HOST` | Porta gRPC do catálogo no host (para usar o `grpcurl`) | `50051` |
| `CATALOGO_TTL` | Tempo de vida de um cardápio no cache | `5m` |
| `CATALOGO_CAPACIDADE` | Máximo de cardápios em memória | `1000` |
| `CATALOGO_PRAZO_MS` | Prazo de cada chamada da API ao cache | `300` |

Se a porta `5432` já estiver em uso por outro PostgreSQL, suba com outra porta, por
exemplo `POSTGRES_PORT=55432 mise run up`. A API continua acessando o banco pela
rede interna do Docker.

### Executar a API fora do Docker

Com o PostgreSQL ativo (`docker compose up -d postgres`):

```powershell
.\gradlew.bat :api:run
```

### Migrações

O esquema do banco vem só das migrações versionadas em
`api/src/main/resources/db/migration`, aplicadas pelo Flyway na subida da API.
Uma migração já aplicada nunca é editada: cada mudança de esquema é um novo
arquivo `V<n>__descricao.sql`.

## Documentação da API

A especificação OpenAPI é gerada a partir do código das rotas e fica disponível
com a API ativa:

- Swagger UI: `http://localhost:8080/swagger`
- Especificação OpenAPI (JSON): `http://localhost:8080/openapi.json`

| Método | Rota | Uso |
|---|---|---|
| `GET` | `/restaurantes?nome=&pagina=&tamanho=` | Lista restaurantes, com filtro por nome e paginação (até 100 por página) |
| `POST` | `/restaurantes` | Cadastra um restaurante |
| `GET`, `PUT`, `DELETE` | `/restaurantes/{id}` | Busca, atualiza e remove um restaurante |
| `GET`, `POST` | `/restaurantes/{id}/itens` | Lista e adiciona itens do cardápio |
| `GET`, `PUT`, `DELETE` | `/restaurantes/{id}/itens/{itemId}` | Busca, atualiza e remove um item |

Os erros seguem o formato *problem details* (RFC 9457), com o tipo de conteúdo
`application/problem+json`. Erros de validação trazem a lista `erros`, com o campo e a
mensagem.

## Executar o serviço Go

```powershell
cd services\catalogo
go run .\cmd\server
```

O serviço sobe um servidor gRPC (`delivery.catalogo.v1.CatalogoService`) com
health check (`grpc.health.v1`) e reflection. Configuração por ambiente:

| Variável | Padrão | Uso |
|---|---|---|
| `CATALOGO_PORTA` | `50051` | Porta do servidor gRPC |
| `CATALOGO_TTL` | `5m` | Tempo de vida de um cardápio no cache |
| `CATALOGO_CAPACIDADE` | `1000` | Máximo de cardápios em memória (despejo LRU) |

Com o [grpcurl](https://github.com/fullstorydev/grpcurl):

```sh
grpcurl -plaintext localhost:50051 list
grpcurl -plaintext localhost:50051 grpc.health.v1.Health/Check
grpcurl -plaintext -d '{"restaurante_id":"r1"}' localhost:50051 delivery.catalogo.v1.CatalogoService/ObterCardapio
```

`catalogo -healthcheck` consulta o health check do servidor local e sai com código 0
se ele estiver `SERVING`. É o que o Docker usa, porque a imagem final (distroless) não
tem shell nem outras ferramentas.

## Build e verificações

No Windows:

```powershell
.\gradlew.bat build
.\gradlew.bat :app:assembleDebug :app:packageUberJarForCurrentOS
.\gradlew.bat ktlintCheck
.\gradlew.bat detekt :shared:detektMetadataMain
cd services\catalogo
go build ./...
go test ./...
```

Com o mise instalado, as tarefas gerais são:

```sh
mise run build
mise run test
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
**Artifacts** de cada execução do GitHub Actions.

## Acessibilidade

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
