# ADR-0003: Implantar a API no Render com o banco no Neon

**Estado:** Aceita  
**Data:** 2026-11-30  
**Issue:** #57 (WEB-S2-T10)

---

## Contexto

A Sprint 2 de Web II pede a API acessível pela internet, com banco gerenciado,
health check e as migrações rodando sem passo manual. A partir do ajuste de 19/11,
basta demonstrar a implantação: a URL no README **ou** evidências (workflow, logs,
prints).

Restrições do projeto:

- **Custo zero.** É um projeto de disciplina, sem cartão de crédito.
- **Imagem pronta.** O `api/Dockerfile` da #55 já gera uma imagem que sobe só com
  variáveis de ambiente (`DATABASE_*`, `PORT`).
- **A API não depende do Go.** Sem `CATALOGO_ENDERECO`, ela sobe com
  `CacheDesligado` e lê direto do Postgres (ADR-0002).

---

## Decisão

- **API no [Render](https://render.com)**, como Web Service no plano gratuito,
  construída a partir do `api/Dockerfile`. A configuração está versionada em
  [`render.yaml`](../../render.yaml) (Blueprint), não em cliques no painel.
- **Banco no [Neon](https://neon.tech)**, PostgreSQL 16 gerenciado, no plano
  gratuito, na região `us-east-1` (Virgínia), a mesma do serviço no Render.
- **Só a API é publicada.** O catálogo Go fica de fora e a API roda sem
  `CATALOGO_ENDERECO`. Isso demonstra na prática a regra da ADR-0002: o sistema
  funciona sem o cache. Os motivos estão em
  [Publicar também o Go](#publicar-também-o-go).

### Segredos

`DATABASE_URL`, `DATABASE_USER` e `DATABASE_PASSWORD` existem apenas como
variáveis de ambiente do serviço no Render. No `render.yaml` elas aparecem com
`sync: false`: o Blueprint declara que a variável existe, mas o valor é digitado
no painel na criação e nunca vai para o Git. No repositório só há os valores de
desenvolvimento local (`.env.example`), que não dão acesso a nada publicado.

O Neon entrega a conexão como `postgresql://usuario:senha@host/banco?sslmode=require&channel_binding=require`,
no formato do `libpq`, e o driver JDBC não entende esse formato. No primeiro deploy,
a string colada como veio derrubou a subida, e o Hikari imprimiu a URL inteira,
**com a senha**, no log de erro.

Por isso, `ConfiguracaoDoBanco` aceita os dois formatos. Quando a URL vem no
formato do provedor (ou é JDBC com `usuario:senha@`), a API monta a URL JDBC só com
host, porta, banco e parâmetros. Ela tira usuário e senha da URL e descarta o
`channel_binding`, que só existe no `libpq`. `DATABASE_USER` e `DATABASE_PASSWORD`,
se definidos, valem mais que as credenciais da URL. Assim, a senha nunca chega à URL
que o Hikari e o Flyway registram, e `ConfiguracaoDoBanco.toString()` a mascara.

### Migrações

Não há passo de migração separado. O Flyway roda dentro da subida da API
(`BancoDeDados.conectar`) antes de o servidor aceitar requisições. Como o Render
só troca a versão antiga pela nova depois que o `/health` da nova responde,
uma migração que falha derruba a subida da versão nova, e a anterior continua
no ar.

Usamos o endpoint **direto** do Neon, não o *pooled* (PgBouncer em modo
*transaction*). O Flyway usa *advisory locks* e sessões longas, que o PgBouncer
nesse modo não garante, e o Hikari da API já faz o papel de pool.

### Deploy contínuo

`autoDeployTrigger: checksPass`: o Render só implanta um commit da `master`
depois que o CI dele passa. O `buildFilter` evita reimplantar a API quando só
o aplicativo, o Go ou a documentação mudam.

### Verificação

O workflow [`implantacao.yml`](../../.github/workflows/implantacao.yml), disparado
à mão, acorda o serviço e confere `/health`, `/openapi.json`, `/swagger` e
`GET /restaurantes` na URL pública. A execução fica no histórico do GitHub
Actions como evidência.

---

## Alternativas consideradas

### Hospedagem da API

| Alternativa | Por que não |
|---|---|
| **Fly.io** | Melhor para contêineres (sem hibernação, regiões no Brasil), mas exige cartão de crédito até no uso gratuito |
| **Railway** | Simples e builda o Dockerfile, mas o plano gratuito virou crédito de teste que acaba |
| **Koyeb** | Plano gratuito com Docker, mas uma instância só e menos documentação; o Render já era a sugestão do plano da sprint |
| **Render** ✅ | Gratuito sem cartão, builda o Dockerfile do repositório, health check nativo e configuração versionável (`render.yaml`) |

### Banco gerenciado

| Alternativa | Por que não |
|---|---|
| **Postgres do Render** | O gratuito expira 30 dias depois de criado, e o banco seria apagado depois da entrega |
| **Supabase** | Postgres completo e gratuito, mas traz autenticação, storage e API REST que não usamos; o projeto pausa depois de uma semana sem uso |
| **Neon** ✅ | Postgres puro, gratuito e sem prazo, acorda sozinho na primeira conexão; nada além do banco |

### Publicar também o Go

O catálogo não foi publicado. O plano da sprint já previa essa saída ("sem
`CATALOGO_ENDERECO`, a API sobe com `CacheDesligado`"), e os motivos são estes, do
mais forte para o mais fraco:

**1. Não há forma gratuita de a API falar gRPC com o Go no Render.** Os dois
caminhos possíveis esbarram em limites documentados da plataforma:

| Caminho | Por que não funciona |
|---|---|
| Rede privada (API → `catalogo:50051`) | O *Private Service* é pago. Um *Web Service* gratuito pode **enviar** tráfego pela rede privada, mas não **receber** |
| Internet pública (API → `catalogo.onrender.com`) | O balanceador do Render termina o TLS e repassa HTTP para o serviço. A própria documentação diz que o Render ainda não tem suporte nativo a gRPC em conexões externas |

Sobraria trocar o gRPC por HTTP/JSON só para caber na hospedagem, o que desfaz o
objetivo da sprint (a conversa gRPC entre API e Go, ADR-0002).

**2. Mesmo que desse, o cache quase não ajudaria aqui.** Ele existe para poupar
a ida ao banco numa leitura repetida. No ambiente publicado:

- **Quase não há leitura repetida.** O tráfego é de demonstração, e a API
  hiberna depois de 15 minutos sem acesso.
- **O cache vive em memória.** Qualquer reinício do Go o esvazia, e o Render
  reinicia instâncias gratuitas quando quer. Com pouco tráfego, quase toda leitura
  seria uma falta, e cada falta custa uma chamada gRPC **a mais** antes do banco.
- **O ganho é pequeno.** O Neon fica na mesma região da API. Medimos no compose
  cerca de 15 ms com o cache contra 34 ms sem ele (#54). Uma instância de 0,1 CPU
  do outro lado da chamada consumiria boa parte dessa diferença.

**3. Exposto na internet, o cache vira um risco.** Sem autenticação entre os
serviços, qualquer pessoa que achasse o endereço poderia chamar
`GuardarCardapio` e gravar um cardápio falso, com outro preço. A API serviria
esse cardápio aos clientes até o TTL vencer, porque um acerto no cache não passa
pelo banco. O *reflection* ligado ainda entregaria o esquema completo dos RPCs.
Publicar exigiria TLS, um token ou mTLS entre API e Go e o *reflection* desligado:
trabalho de segurança que não cabe no prazo.

**O que isto demonstra.** A ADR-0002 promete que a API nunca depende do Go. Em
produção, isso deixa de ser um teste e passa a ser o ambiente real: a API está no
ar sem o catálogo. O Go continua demonstrado onde a comunicação gRPC funciona de
verdade: no `docker compose` (com os três serviços `healthy` e a API seguindo
quando o catálogo para), nos testes com `-race` e no CI.

**Para publicar o Go depois:** o catálogo como *Private Service* (plano pago) na
mesma região da API. A API pode continuar no plano gratuito, porque só precisa
**enviar** pela rede privada. Depois, `CATALOGO_ENDERECO` apontando para o nome
interno do catálogo e o *reflection* desligado por variável de ambiente. Fora do Render, o Fly.io tem rede privada entre as
aplicações, mas exige cartão (veja acima).

---

## Consequências

**Positivas**

- Implantação reproduzível: o `render.yaml` descreve o serviço, e qualquer
  integrante recria tudo pelo painel do Render apontando para o repositório.
- Nenhum segredo no Git, e nenhum passo manual de migração.
- A versão publicada sempre passou pelo CI.
- A demonstração "funciona sem o Go" deixa de ser um teste e passa a ser o
  ambiente real.

**Negativas e riscos aceitos**

- **Hibernação.** O Render gratuito desliga o serviço depois de 15 minutos sem
  tráfego. O primeiro acesso seguinte espera a API subir de novo: a JVM, o
  Flyway e o Ktor levaram 100 s numa simulação local com os limites do plano
  (512 MB e 0,1 CPU). O Neon também suspende o banco sem uso, mas acorda
  em menos de um segundo.
- **Pouca máquina.** A instância gratuita tem 512 MB e 0,1 CPU. A JVM roda com
  `-XX:MaxRAMPercentage=75` e o *Serial GC*, que ocupa menos memória e menos CPU
  que o G1 padrão. Na simulação, a API ficou em cerca de 160 MB depois de subir.
- **Build lento.** O Render compila o Gradle do zero dentro do Docker a cada
  implantação (o cache de build do Docker não é garantido entre builds), alguns minutos
  por deploy.
- **Região nos EUA.** O plano gratuito do Render não tem região no Brasil;
  a latência para o app fica em torno de 150 ms por requisição.
- **Sem o cache de cardápios em produção.** Toda leitura de cardápio vai ao banco,
  como antes da ADR-0002.

---

## Referências

- [Blueprint (`render.yaml`)](https://render.com/docs/blueprint-spec)
- [Planos gratuitos do Render](https://render.com/docs/free)
- [Conectar ao Neon com Java](https://neon.tech/docs/guides/java)
- [Pooling de conexões no Neon](https://neon.tech/docs/connect/connection-pooling)
