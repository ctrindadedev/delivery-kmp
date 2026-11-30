# ADR-0002 — Separar o cache de cardápios num microsserviço Go

**Estado:** Aceita  
**Data:** 2026-11-23  
**Revisada em:** 2026-11-29: implementação concluída (#52 a #56)  
**Issue:** #51 (WEB-S2-T2), ligada à #13

---

## Contexto

A Sprint 2 de Web II pede um microsserviço em Go que tenha motivo para existir
fora da API Ktor e que converse com ela por gRPC. Os candidatos que o domínio de
delivery oferece hoje:

| Candidato | Tipo de trabalho | Por que não (ou sim) |
|---|---|---|
| Cálculo de frete / tempo de entrega | E/S com terceiros | Não existe endereço nem entregador no domínio ainda |
| Notificação de pedido | Agendamento / fila | Não existe pedido no domínio ainda |
| Geração de relatório | Processamento | Sem volume de dados que justifique |
| **Cache de cardápios** | Concorrência + memória | Rota mais lida do sistema, dado muda pouco |

Abrir um restaurante no app dispara `GET /restaurantes/{id}/itens`, que hoje vai
ao Postgres a cada chamada. O cardápio é lido muito mais do que é alterado: o
dono muda preço ou disponibilidade algumas vezes por dia, e os clientes abrem o
restaurante o dia inteiro. É uma leitura repetida e cacheável.

Há uma restrição da disciplina: **o serviço Go não pode dividir tabelas com a API.**
Isso decide quem busca o dado quando o cache não tem.

---

## Decisão

**O serviço `catalogo` (Go) mantém em memória os cardápios mais lidos, com
expiração e invalidação, para tirar a leitura repetida do Postgres.**

O padrão é **cache-aside, com a API como fonte da verdade**:

```
GET /restaurantes/{id}/itens
  API → catalogo.ObterCardapio(id)                       [deadline curto]
     ├─ acerto  → responde com o cache
     ├─ falta   → API lê do Postgres → catalogo.GuardarCardapio(id, itens) → responde
     └─ Go fora / prazo estourado → API lê do Postgres e responde normalmente

POST/PUT/DELETE de item, DELETE de restaurante
  API grava no Postgres → catalogo.InvalidarCardapio(id)
```

- **O Go não tem banco.** Ele recebe o cardápio pronto da API e não conhece
  `restaurante` nem `item_cardapio`.
- **A API não depende do Go.** Toda chamada tem prazo, e qualquer falha
  (`UNAVAILABLE`, `DEADLINE_EXCEEDED`) faz a API seguir pelo banco. O cache é
  uma otimização, nunca um caminho obrigatório.
- **Expiração e tamanho limitados.** Há TTL por entrada (é a rede de segurança se
  uma invalidação se perder) e uma capacidade máxima com despejo LRU, de modo que
  só os cardápios mais acessados ficam em memória.
- **A unidade de cache é o cardápio inteiro de um restaurante**, não uma página.
  A API pagina em memória quando acerta o cache.
- **Contrato** em `protos/`, pacote `delivery.catalogo.v1`, com três RPCs:
  `ObterCardapio`, `GuardarCardapio` e `InvalidarCardapio`.

### Por que fora da API

Um cache dentro do processo da API funcionaria enquanto houver uma única
instância. Com duas réplicas atrás de um balanceador, cada uma teria seu próprio
cache: o `PUT` que chega na réplica A invalida só o cache de A, e a réplica B
continua servindo o preço antigo até o TTL vencer. Um serviço único de cache
centraliza a invalidação. Além disso, o modelo de concorrência do Go (goroutine
por requisição, `sync.Mutex` num mapa em memória) atende muitas leituras
simultâneas com pouco consumo de memória e partida rápida.

---

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Cache dentro da API (Caffeine ou mapa local) | Mais simples, mas cada réplica tem o seu e a invalidação não se propaga; também não cumpre o objetivo da sprint (Go + gRPC) |
| Redis como cache compartilhado | Resolve a propagação, mas é mais uma infraestrutura para operar, e o "serviço" passaria a ser só um cliente de Redis |
| Read-through no Go (o Go busca o cardápio na falta) | O Go precisaria ler as tabelas da API (proibido: tabelas compartilhadas) ou chamar a API por HTTP (dependência circular: API → Go → API) |
| Sem cache | O mais simples, mas toda abertura de restaurante vai ao banco; não há trabalho que justifique um serviço Go |

---

## Consequências

- ✅ Responsabilidade única e pequena: o Go guarda, entrega e esquece cardápios
- ✅ Nenhuma tabela compartilhada: o Go não tem banco, e o esquema continua só da API
- ✅ A API continua de pé sem o Go, e o deploy pode publicar só a API
- ✅ Invalidação centralizada, que funciona com várias réplicas da API
- ⚠️ Mais um processo para buildar, empacotar, monitorar e subir no compose
- ⚠️ Consistência eventual: se a chamada `InvalidarCardapio` falhar depois de uma
  escrita, o cardápio antigo pode ser servido até o TTL vencer. O TTL precisa ser
  curto (minutos), e essa janela é aceita
- ⚠️ Na falta, a leitura custa uma ida e volta gRPC a mais do que ir direto ao banco
- ⚠️ O cache é volátil: reiniciar o Go esvazia tudo, e as primeiras leituras
  depois disso voltam ao banco
- ⚠️ A API passa a ler o cardápio inteiro na falta para guardar no cache, em vez
  de só a página pedida. Para cardápios de dezenas de itens isso é irrelevante

**Critério de revisão:** se a API passar a rodar em uma única instância por tempo
indeterminado e o custo operacional do Go pesar, reavaliar o cache em processo
(Caffeine) na própria API, mantendo a mesma porta `CacheDeCardapios`.

---

## O que a implementação acrescentou

Decisões tomadas ao implementar (#53 a #55), dentro do que esta ADR já previa:

- **Prazo de 300 ms por chamada**, configurável por `CATALOGO_PRAZO_MS`. É folgado para
  uma ida e volta na mesma rede e curto o bastante para que o Go fora do ar custe pouco
  na leitura.
- **`GuardarCardapio` em segundo plano.** A API responde ao cliente sem esperar o Go
  guardar o cardápio. `ObterCardapio` e `InvalidarCardapio` continuam síncronos: a
  invalidação precisa acontecer antes da resposta da escrita.
- **A porta nunca lança exceção.** `CacheDeCardapios.obter` devolve `null` em qualquer
  falha, e o adaptador registra o motivo no log (`NOT_FOUND` em silêncio,
  `UNAVAILABLE` e `DEADLINE_EXCEEDED` como aviso).
- **Conexão antecipada.** O canal gRPC começa a conectar na subida da API. Sem isso, a
  primeira leitura estourava os 300 ms só para abrir a conexão.
- **Com o contêiner do Go parado**, as chamadas falham por `DEADLINE_EXCEEDED`, não por
  `UNAVAILABLE`: cada leitura espera o prazo inteiro antes de ir ao banco. Um
  *circuit breaker* resolveria isso e fica como melhoria.
- **Sem `CATALOGO_ENDERECO`, a API usa `CacheDesligado`** (objeto nulo) e não abre
  conexão nenhuma. É assim que a API pode ser publicada sem o Go.

---

## Onde está no código

- `protos/delivery/catalogo/v1/catalogo.proto`: o contrato, verificado com `buf lint`
  e `buf breaking` no CI
- `services/catalogo/internal/cache/cache.go`: o cache em si (TTL, LRU, `sync.Mutex`)
- `services/catalogo/internal/grpcapi/`: servidor gRPC, tradução de erros, health check
  e log das chamadas
- `services/catalogo/cmd/server/`: configuração por ambiente, desligamento gracioso e o
  subcomando `-healthcheck` usado pelo Docker
- `api/src/main/kotlin/br/caio/delivery/aplicacao/CacheDeCardapios.kt`: a porta e o
  `CacheDesligado`
- `api/src/main/kotlin/br/caio/delivery/aplicacao/ServicoDeItens.kt:27`: `listar`, que
  consulta o cache; `criar`, `atualizar` e `remover` (`:43`, `:54`, `:65`) invalidam
- `api/src/main/kotlin/br/caio/delivery/aplicacao/ServicoDeRestaurantes.kt:33`:
  `remover` restaurante, que invalida
- `api/src/main/kotlin/br/caio/delivery/infra/grpc/`: o adaptador gRPC e a configuração
  lida do ambiente
- `api/src/test/kotlin/br/caio/delivery/ArquiteturaTest.kt`: regra que proíbe `io.grpc`
  no núcleo da API
- `docker-compose.yml`: o serviço `catalogo` ao lado da API e do PostgreSQL
