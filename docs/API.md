# GeoFiber Backend — Guia da API

API REST open source para cadastrar e documentar redes FTTH: OLTs, cabos, tubos e fibras,
caixas (CTO/CEO/DIO), bandejas, emendas, conexões, splitters, portas de atendimento e clientes.

A referência completa de cada endpoint (campos, tipos, exemplos e respostas) fica no
**Swagger**. Este guia explica o modelo, as regras e a ordem de cadastro.

| | |
|---|---|
| Swagger UI | `http://localhost:8080/swagger-ui.html` |
| Especificação OpenAPI (JSON) | `http://localhost:8080/v3/api-docs` |
| Prefixo de todos os endpoints | `/api/v1` |

O Swagger e o OpenAPI só respondem com `API_DOCS_ENABLED=true` no `.env` (desenvolvimento). Em
produção, deixe a variável sem valor: as duas rotas devolvem `404`. Regras de negócio (RN) e requisitos
técnicos (RT): [`SPECS.md`](SPECS.md). Como subir o projeto: [`README.md`](../README.md).

## Autenticação

Todas as rotas, exceto `/api/v1/auth/login`, `/refresh`, `/logout` e a documentação, exigem o
header `Authorization: Bearer <accessToken>`.

**Provedores.** Cada provedor de internet tem a própria rede, e uma pessoa pode trabalhar para
vários. O access token vale para **um** provedor: tudo o que a API lê e grava é desse provedor.
Elemento de outro provedor responde `404`.

1. `POST /api/v1/auth/login` com `{"email", "password"}` (opcional `"tenantId"`) → `200` com
   `{"accessToken", "expiresIn"}` (segundos) e o cookie `geofiber_refresh`. Sem `tenantId`, entra no
   último provedor usado (ou no primeiro por nome). Credenciais erradas, ou `tenantId` de um provedor
   que não é dela → `401`. Sem nenhum provedor ativo → `403`. Depois de 5 erros em 15 minutos para o
   mesmo e-mail e origem → `429` com `Retry-After` (segundos) por 15 minutos.
2. Use o `accessToken` no header. Ele vale 15 minutos.
3. `POST /api/v1/auth/refresh` (sem corpo; o navegador envia o cookie) → `200` com um novo
   `accessToken` e um cookie novo. O refresh antigo deixa de valer. Sem cookie válido → `401`.
4. `POST /api/v1/auth/logout` → `204` e o cookie é expirado.
5. `GET /api/v1/auth/me` → `200` com `{"id", "name", "email", "platformAdmin", "tenant", "tenants"}`.
   `tenant` é o provedor atual (`null` para o dono da plataforma sem provedor) e `tenants` a lista dos
   provedores da pessoa; cada um `{"id", "name", "kind" (STANDARD|SANDBOX), "role", "expiresAt"}`.
6. `POST /api/v1/auth/switch-tenant` com `{"tenantId"}` (e o cookie) → `200` como o login, já no outro
   provedor; o refresh antigo deixa de valer. Provedor que não é dela → `404`. Depois de trocar,
   recarregue tudo: os dados em memória eram do provedor anterior.
7. `PUT /api/v1/auth/password` com `{"currentPassword", "newPassword"}` → `200` como o login (token e
   cookie novos, no mesmo provedor). Qualquer sessão pode, inclusive o Visualizador. Senha atual errada →
   `400 "A senha atual não confere."`; nova com menos de 8 caracteres → `400 "A senha precisa ter pelo
   menos 8 caracteres."`. Todas as outras sessões da pessoa caem (RN-45).

**Para o frontend:** use `credentials: 'include'` nas chamadas (o cookie é `HttpOnly`, o JavaScript
não o lê). A origem do front precisa estar em `CORS_ALLOWED_ORIGINS`. O cookie é `Secure`, então
o navegador só o aceita por HTTPS (ou em `localhost`).

Respostas: `401` (sem token, credenciais inválidas ou sessão expirada) e `403` (usuário sem
permissão; um `VIEWER` que tenta alterar a rede recebe o detalhe "Seu acesso é só para consultar a rede.").

**Usuários do provedor (só `ADMIN` do provedor atual):**
- `GET /api/v1/users` → `200` com os membros deste provedor (ativos e inativos), por nome. Sem senha.
  `role` e `active` são do vínculo com este provedor.
- `POST /api/v1/users` com `{"name", "email", "password", "role"}` (`ADMIN`, `MEMBER` ou `VIEWER`) → `201` com
  `{"user", "existingUser"}`. Se o e-mail já tem conta (em outro provedor), só ganha o vínculo: nome e
  senha não mudam e `existingUser` é `true`. Já membro → `409`. Numa demonstração, e-mail existente → `409`.
  E-mail de uma conta que só existe em demonstrações (cadastrada por um visitante) → `409` "Este e-mail é de
  uma conta de demonstração. Use outro e-mail." (vale também para a equipe e a criação de provedor em
  `/platform`).
- `PATCH /api/v1/users/{id}/active` com `{"active": false}` → desativa o vínculo; o acesso a este
  provedor cai na próxima requisição. Não vale para a própria conta (`409`).
- `PATCH /api/v1/users/{id}/role` com `{"role"}` → muda o papel neste provedor. Não vale para a própria
  conta (`409`).
- `PUT /api/v1/users/{id}/password` com `{"password"}` → redefine e revoga as sessões. Quem também está
  em outro provedor → `409` (só a pessoa troca a própria senha).
- Usuário de outro provedor → `404`.

**Plataforma (só o dono da plataforma, `platformAdmin`):**
- `GET /api/v1/platform/tenants` → provedores por nome:
  `{"id", "name", "kind", "active", "createdAt", "memberCount", "elementCount"}`. Sem dados da rede.
- `POST /api/v1/platform/tenants` com `{"name", "admin": {"name", "email", "password"}}` → `201`. E-mail
  que já tem conta só ganha o vínculo.
- `GET /api/v1/platform/tenants/{id}` → o mesmo resumo de um provedor (`404` se não existe).
- **Equipe de um provedor** `/api/v1/platform/tenants/{id}/members`, com as mesmas regras e respostas de
  `/users`: `GET` (membros), `POST` (`{"name","email","password","role"}` → `201` `{"user","existingUser"}`),
  `PATCH /{userId}/active` (desativar = remover do provedor), `PATCH /{userId}/role`, `PUT /{userId}/password`
  (`409` se a pessoa está em outro provedor). Provedor inexistente → `404`.
- **Pessoas** `/api/v1/platform/users`: `GET` → contas por nome
  `{"id","name","email","active","platformAdmin","memberships":[{"tenantId","tenantName","tenantKind","role","active"}]}`;
  `PATCH /{id}` com `{"active"}` bloqueia/desbloqueia a conta inteira (bloqueada não entra em nenhum
  provedor, sessões caem na hora; a própria conta → `409`); `PUT /{id}/password` com `{"password"}` → `204`
  troca a senha de qualquer conta e encerra as sessões. Conta inexistente → `404`.
- `PATCH /api/v1/platform/tenants/{id}` com `{"name"}` e/ou `{"active"}` → `200`. Desativado, os membros
  perdem o acesso na hora.
- O dono da plataforma sem provedor não lê a rede (`403`); para documentar uma rede, ele precisa ser
  membro de um provedor.

**Papéis** (por provedor): `ADMIN` lê, altera a rede e cuida da equipe; `MEMBER` lê e altera a rede;
`VIEWER` só lê (`GET`). A rede é do provedor: qualquer `ADMIN` ou `MEMBER` altera o que outra pessoa
criou. O criador (`created_by`) fica só como histórico.

**Configuração** (variáveis de ambiente ou `.env`):
- `GEOFIBER_JWT_SECRET`: chave de pelo menos 32 bytes. Obrigatória.
- `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_NAME`: usados só na primeira subida, quando não há
  usuário. Sem eles, a aplicação não sobe nessa situação.

### Sessão no navegador

- **Access token só em memória** (nunca `localStorage`/`sessionStorage`). Ao abrir o app, chame
  `POST /auth/refresh`: `200` entra, `401` mostra o login.
- **Renovação proativa** `expiresIn − 60` s depois de cada login ou refresh.
- **Renovação reativa:** um `401` numa chamada (fora de `/auth/*`) dispara **um único** refresh; quem
  chegar enquanto ele está em andamento espera o mesmo. Com `200`, repita a chamada uma vez; com `401`,
  limpe a sessão e vá ao login. Dois refreshes simultâneos com o mesmo cookie contam como reuso e o
  backend encerra todas as sessões da pessoa.
- **Rede caiu no refresh** não é sessão encerrada: só o `401` do refresh encerra.
- **Conta desativada ou senha trocada:** o próximo refresh dá `401`; o access token atual ainda vale até
  15 minutos (esperado).
- **Duas abas:** cada uma tem o próprio access token e renova pelo cookie compartilhado; o logout numa
  aba só aparece na outra no próximo `401`.

| Status | Quando | `detail` |
|---|---|---|
| `401` | Sem token, token inválido ou expirado | `Autenticação necessária.` |
| `401` | Login errado, conta desativada, refresh inválido | `Credenciais inválidas ou sessão expirada.` |
| `403` | `VIEWER` tentando alterar a rede | `Seu acesso é só para consultar a rede.` |
| `403` | Rota de administrador ou da plataforma sem o papel | `Acesso negado.` |
| `409` | Desativar ou mudar o papel da própria conta | (mensagem própria) |
| `409` | E-mail já membro deste provedor | `E-mail já cadastrado.` |
| `400` | Senha com menos de 8 caracteres | `A senha precisa ter pelo menos 8 caracteres.` |
| `429` | 5 logins errados em 15 min (mesmo e-mail e origem) | `Muitas tentativas de entrar. Espere 15 minutos e tente de novo.` |

## Modelo da rede

```
OLT ── porta PON ──(ponta A)── fibra ──(ponta B)──┐
                                                  │   dentro de uma caixa (CEO/CTO/DIO):
                                                  ├── emenda (fusão, numa bandeja)
                                                  ├── conexão por conector
                                                  └── porta de entrada de splitter
                                                          │
                                         saídas do splitter ── fibra (cascata para outra caixa)
                                                          │
                                         CTO: porta de atendimento ── cliente
```

- **Cabo**: traçado no mapa (`LineString`), capacidade de fibras e comprimento em metros
  calculado pelo PostGIS. Tem **tubos**, e cada tubo tem **fibras** numeradas no tubo e no cabo.
- **Módulo da porta PON (SFP)**: cada provedor tem um catálogo (`GET /pon-modules`, que na primeira leitura já
  traz GPON B+/C+/C++ e XGS-PON N1/N2/E1; só `ADMIN` cadastra, altera e exclui). A porta escolhe um com
  `PUT /olts/{oltId}/ports/{portId}/module` `{"ponModuleId": ...}` ou, em lote, `PUT /olts/{oltId}/ports/module`
  `{"ponModuleId": ..., "slotNumber": 1}`. A porta responde `ponModuleId` e `ponModuleName`. Regras em SPECS RN-49.
- **Elementos do cabo** (`/cables/{id}/attachments`): lista ordenada das caixas e OLTs por onde
  o cabo passa (`START`, `PASS_THROUGH`..., `END`). Uma fibra só pode ser ligada num elemento
  dessa lista. A continuidade é sempre declarada e **nunca deduzida pela proximidade no mapa**.
- **Pontas de fibra**: toda fibra tem as pontas **A** (lado da OLT) e **B** (lado do cliente),
  criadas junto com ela. Toda ligação (porta, emenda, conexão) usa uma ponta, e cada ponta só
  pode estar numa ligação por vez.
- **Sangria (fibra cortada)**: `POST /fibers/{fiberId}/cuts` com `{"boxId": ...}` corta a fibra numa
  caixa de passagem do cabo; ela vira dois pedaços (mesmo número e cor), com `startBoxId`/`endBoxId`, e as
  pontas novas nascem livres na caixa. `DELETE /fibers/{fiberId}/cuts/{boxId}` junta de volta (pontas do
  corte livres). Regras completas em SPECS RN-46.
- **Caixa**: `CTO`, `CEO` ou `DIO`. `trayCapacity` limita as bandejas. Numa CTO,
  `powerCapacity` é o número máximo de **portas de atendimento** (numeradas de 1 até esse valor).
- **Splitter**: porta 1 é a entrada; as portas 2..N+1 são as saídas. Numa CTO, o splitter é por
  padrão **conectorizado** (`connectorized: true`): cada saída vira uma porta de atendimento e não
  recebe fibra. Envie `"connectorized": false` para fundir fibras nas saídas. O campo vem sempre na
  resposta (`createServicePorts`, o nome antigo, só vale sem ele). No `PUT /boxes/{boxId}/splitters/{id}`,
  `connectorized` troca o tipo quando nenhuma saída tem fibra nem cliente; ausente, o tipo fica.
- **Splitter ligado em splitter** (derivação): `PUT /splitters/{splitterId}/ports/{outputPortId}/feed` com
  `{"inputPortId": ..., "attenuationDb": 0.5}` liga a saída de um splitter "para fusões" à entrada de outro
  da mesma caixa, sem fibra entre eles; `DELETE` no mesmo caminho desfaz. As duas portas mostram a outra
  em `linkedPortId` (e a perda em `linkAttenuationDb`). Regras completas em SPECS RN-47.
- **Splitter desbalanceado**: com `"balanced": false`, envie `"outputShares": [10, 90]` (uma porcentagem por
  saída, somando 100). Cada saída responde `sharePercent` e `defaultAttenuationDb` (perda padrão: tabela no
  balanceado, `10·log10(100/%) + 0,5` no desbalanceado); `attenuationDb`, quando gravado, vence. Splitters
  desbalanceados antigos vêm sem porcentagens: informe-as com `PUT /boxes/{boxId}/splitters/{id}`. Regras em
  SPECS RN-48.
- **Porta de atendimento** (só em CTO): onde o drop do cliente é conectado. É alimentada por
  **uma** saída de splitter da mesma caixa **ou** por uma ponta de fibra.
- **Cliente**: ligado a uma porta de atendimento livre e com fonte óptica. Tem situação
  `ACTIVE`, `BLOCKED` ou `CANCELLED` e um histórico de mudanças (`GET /customers/{id}/history`).

### Ponta usada por padrão em cada ligação

| Ligação | Ponta padrão | Campo para mudar |
|---|---|---|
| Porta de OLT | A | `fiberEnd` |
| Entrada de splitter | B | `fiberEnd` |
| Saída de splitter | A | `fiberEnd` |
| Porta de atendimento | B | `fiberEnd` |
| Emenda: fibra de entrada / de saída | B / A | `inputFiberEnd` / `outputFiberEnd` |
| Conexão por conector | obrigatório | `fiberAEnd` / `fiberBEnd` |

Mude a ponta quando o cabo tiver sido desenhado no sentido contrário ao do sinal.

### Status

- **Fibra**: `AVAILABLE` e `OCCUPIED` são automáticos, conforme as ligações. `BROKEN` e
  `RESERVED` são definidos em `PUT /tubes/{tubeId}/fibers/{fiberId}/status` (só com a fibra
  desconectada) e impedem novas ligações.
- **Portas** (OLT, splitter, atendimento): `OCCUPIED` é automático. `FREE`, `RESERVED` e `FAULTY`
  podem ser enviados no campo `status`. `FAULTY` vale mesmo com algo ligado: a porta de
  atendimento com defeito mantém o cliente e volta a `OCCUPIED` quando reparada (status `FREE` ou vazio).
- **Cliente** (`status` no `POST`/`PUT /customers`, padrão `ACTIVE`):
  - `BLOCKED`: serviço suspenso; o cliente continua na porta.
  - `CANCELLED`: a porta é liberada (fica `FREE`, ou `FAULTY` se estava com defeito) e o cliente
    continua cadastrado. Para religar, volte a `ACTIVE` informando a porta.
  - Cada mudança de situação ou de porta entra no histórico com a data e a porta do momento.
    Encerre contratos com `CANCELLED`; o `DELETE` é só para cadastro feito por engano e apaga o histórico.

## Exemplo completo: da OLT ao cliente

Coordenadas em WGS 84, com **longitude antes de latitude**. Os ids vêm das respostas anteriores.

1. **OLT e porta PON**
   ```http
   POST /api/v1/olts
   {"name":"OLT-CENTRO","model":"OLT X","location":{"longitude":-46.6333,"latitude":-23.5505}}

   POST /api/v1/olts/{oltId}/ports
   {"slotNumber":1,"portNumber":1}
   ```
2. **Caixas**: uma CEO no caminho e uma CTO com 8 portas de atendimento.
   ```http
   POST /api/v1/boxes
   {"name":"CEO-01","type":"CEO","trayCapacity":2,"location":{"longitude":-46.6320,"latitude":-23.5510}}

   POST /api/v1/boxes
   {"name":"CTO-01","type":"CTO","powerCapacity":8,"location":{"longitude":-46.6300,"latitude":-23.5520}}
   ```
3. **Cabos e seus elementos**: um alimentador da OLT até a CEO e um de distribuição da CEO até a CTO.
   ```http
   POST /api/v1/cables
   {"name":"FEEDER-01","role":"FEEDER","fiberCapacity":12,
    "coordinates":[{"longitude":-46.6333,"latitude":-23.5505},{"longitude":-46.6320,"latitude":-23.5510}]}

   PUT /api/v1/cables/{feederId}/attachments
   [{"role":"START","oltId":"{oltId}"},{"role":"END","boxId":"{ceoId}"}]

   POST /api/v1/cables
   {"name":"DIST-01","role":"DISTRIBUTION","fiberCapacity":12,
    "coordinates":[{"longitude":-46.6320,"latitude":-23.5510},{"longitude":-46.6300,"latitude":-23.5520}]}

   PUT /api/v1/cables/{distId}/attachments
   [{"role":"START","boxId":"{ceoId}"},{"role":"END","boxId":"{ctoId}"}]
   ```
4. **Tubos e fibras**: crie a estrutura do cabo de uma vez. Cada tubo é preenchido com fibras
   até a capacidade, nas cores ABNT (verde, amarelo, branco, azul…), numeradas no cabo em
   sequência. Tudo numa única transação: se algo falhar, nada é criado.
   ```http
   POST /api/v1/cables/{feederId}/structure
   {"tubes":[{"tubeNumber":1,"capacity":12,"color":"GREEN"}]}
   ```
   Faça o mesmo no cabo de distribuição. Os ids das fibras vêm na resposta ou em
   `GET /api/v1/cables/{cableId}/fibers`. Para tubos ou fibras avulsos ainda existem
   `POST /cables/{cableId}/tubes` e `POST /tubes/{tubeId}/fibers`.
5. **Ligar a fibra do alimentador à porta PON** (usa a ponta A).
   ```http
   PUT /api/v1/olts/{oltId}/ports/{portId}
   {"slotNumber":1,"portNumber":1,"fiberId":"{feederFiberId}"}
   ```
6. **Fusão na CEO**: a bandeja precisa existir antes. A posição pode ser fornecida
   (para manter fidelidade com a caixa real) ou será a próxima livre.
   ```http
   POST /api/v1/boxes/{ceoId}/trays
   {"trayNumber":1,"capacity":12}

   POST /api/v1/boxes/{ceoId}/splices
   {"trayNumber":1,"positionNumber":2,"attenuationDb":0.05,"inputFiberId":"{feederFiberId}","outputFiberId":"{distFiberId}"}
   ```
   Se omitir `positionNumber`, o sistema encontra a próxima posição livre.
7. **Splitter na CTO**: gera as portas de atendimento 1..8. Ligue a fibra de distribuição na
   entrada (porta 1 do splitter, ponta B).
   ```http
   POST /api/v1/boxes/{ctoId}/splitters
   {"ratio":"RATIO_1_8","balanced":true}

   PUT /api/v1/splitters/{splitterId}/ports/{inputPortId}
   {"fiberId":"{distFiberId}"}
   ```
8. **Cliente** numa porta de atendimento (veja os ids em `GET /api/v1/boxes/{ctoId}/service-ports`).
   ```http
   POST /api/v1/customers
   {"name":"Maria","contractCode":"CT-0001","address":"Rua A, 10",
    "location":{"longitude":-46.6298,"latitude":-23.5522},"servicePortId":"{servicePortId}"}
   ```

Para CTOs **sem splitter**, crie a porta de atendimento alimentada por uma fibra:
`POST /api/v1/boxes/{ctoId}/service-ports` com `{"portNumber":1,"fiberId":"{fiberId}"}`.
Para ligar fibras por conector (ex.: cordão num DIO), use `POST /api/v1/boxes/{boxId}/connections`.

## Para o frontend

**CORS.** A API aceita chamadas do navegador vindas de `http://localhost:4200` (padrão). Para
outras origens, defina a variável `CORS_ALLOWED_ORIGINS` com as origens separadas por vírgula
(ex.: `CORS_ALLOWED_ORIGINS=http://localhost:4200,https://mapa.exemplo.com`). O header
`Location` das respostas `201` fica visível ao frontend.

**Leituras prontas para tela.**

| Endpoint | Uso |
|---|---|
| `GET /api/v1/boxes/{boxId}/overview` | Diagrama da caixa numa chamada: `box`, `cables`, `trays`, `splices`, `splitters` (com portas), `servicePorts`, `connections`, `customers`. |
| `GET /api/v1/boxes/{boxId}/cables` / `GET /api/v1/olts/{oltId}/cables` | Cabos que chegam ao elemento, com `attachmentRole` (START, PASS_THROUGH, END). |
| `GET /api/v1/cables/{cableId}/fibers?boxId=` | Fibras do cabo com tubo, status e, em `ends`, a ligação de cada ponta. Fibra cortada aparece em pedaços (`startBoxId`/`endBoxId`); com `boxId`, só os pedaços que passam pela caixa. |

Em `ends[].link`, `type` diz a que a ponta está ligada: `OLT_PORT`, `SPLITTER_PORT`,
`SERVICE_PORT`, `FUSION` ou `CONNECTOR`. `id` é o da porta, da emenda ou da conexão, e
`elementId` é a OLT ou caixa onde a ligação está. Em `FUSION`/`CONNECTOR`, `peerFiberId` e
`peerFiberEnd` apontam para a fibra do outro lado, o que permite seguir o sinal fibra a fibra.
`link` é `null` quando a ponta está livre.

**Coordenadas.** A API usa `{"longitude": …, "latitude": …}`. Leaflet espera `[lat, lng]` e
GeoJSON espera `[lng, lat]`: converta com cuidado (pontos no oceano costumam ser ordem trocada).

**Tipos TypeScript.** Gere os modelos a partir da especificação em vez de escrevê-los à mão, por
exemplo: `npx openapi-typescript http://localhost:8080/v3/api-docs -o src/api/schema.d.ts`.

## Demonstração (sem cadastro)

Pública (sem token) e **desligada por padrão**: só existe com `DEMO_ENABLED=true` no servidor.

- `GET /api/v1/demo` → `200` `{"enabled": true|false}`. Serve para o front decidir se mostra o botão
  "Experimentar sem cadastro".
- `POST /api/v1/demo/sessions` (sem corpo) → `200` **igual ao login**: `{"accessToken", "expiresIn"}` e o
  cookie `geofiber_refresh`. Cria um provedor de demonstração (`kind` `SANDBOX`, nome "Demonstração") que
  vale **24 h**, com uma rede de exemplo e um visitante `ADMIN` (`visitante-<8 hex>@demo.geofiber`). Cada
  visitante vê só o próprio sandbox, e os dados são apagados depois que vencem (limpeza a cada hora).
- **Começar de novo:** o mesmo `POST` com `Authorization: Bearer <token do visitante>` abre uma nova
  demonstração e, depois que ela abriu, **apaga a anterior** (não espera vencer e libera a vaga). Com token de
  um provedor de verdade, ou sem token, nada é apagado.

| Status | Quando |
|---|---|
| `404` | Demonstração desligada (`DEMO_ENABLED` não é `true`). |
| `429` | Mais de 5 demonstrações na última hora do mesmo endereço: "Muitas demonstrações abertas deste endereço. Espere uma hora e tente de novo." |
| `503` | Já há 50 demonstrações ativas: "A demonstração está cheia agora. Tente de novo mais tarde." |

**Para o frontend:** chame `GET /demo` ao abrir a tela de entrada; com `enabled: true`, mostre o botão e,
ao clicar, `POST /demo/sessions` com `credentials: 'include'`, guarde o `accessToken` em memória e recarregue
o app, como depois de um login. O provedor da sessão aparece em `/auth/me` com `kind: "SANDBOX"` e
`expiresAt` (use para a faixa "os dados somem em N h"). Vencida a demonstração, o próximo pedido responde
`401` e o refresh também falha: leve a pessoa à tela de entrada. Não mostre o texto `SANDBOX` na tela.
O limite por endereço depende do IP real: atrás de proxy, `server.forward-headers-strategy=native`.

## Importação de rede (KML/KMZ)

`POST /api/v1/imports/network` recebe uma lista pronta, já lida e agrupada pelo front. O backend
não lê arquivo. Responde `201` e grava tudo numa única transação: se qualquer item falhar, nada é
gravado.

- `usageStatus` é obrigatório e vale para os itens criados.
- `elements`: `CREATE` (caixa ou OLT, com `name`, `kind` e, em caixa, `type` CTO/CEO/DIO) ou
  `MOVE` (troca só a localização de um `id` existente).
- `cables`: `CREATE` (com `name`, `role`, `fiberCapacity` e `coordinates`, no mínimo 2 pontos) ou
  `RESHAPE` (troca só o traçado de um `id` existente).
- `ref` é uma chave livre do front, única na requisição. Pontas `start`/`end` do cabo usam `ref`,
  `boxId` ou `oltId` (uma só chave; ausente é permitido).

Resposta:

```json
{
  "created": { "boxes": 180, "olts": 1, "cables": 340, "attachments": 287 },
  "moved": 2,
  "reshaped": 0,
  "ids": { "p-12": "uuid-novo", "l-3": "uuid-novo", "p-77": "uuid-existente" }
}
```

Erros: `400 "Invalid import"` traz `errors` com `ref`, `field` e `message` de cada item inválido;
`400 "Import exceeds 10000 items"`; `404` para `MOVE`/`RESHAPE` de id inexistente; `409
"Import has elements that already exist"` e `409 "Cable has connected fibers and cannot be
reshaped"`.

## Rastreio da fibra

`GET /api/v1/trace/{kind}/{id}?direction=UPSTREAM|DOWNSTREAM` devolve o caminho do sinal a partir
de um ponto da rede, em ordem: até a OLT (`UPSTREAM`) ou até os clientes (`DOWNSTREAM`). Só leitura.

- `kind`: `FIBER_END` (id da ponta), `FIBER`, `BOX`, `SPLITTER`, `SPLICE` (id da emenda) ou
  `SPLITTER_PORT`.
- `status`: `REACHED_OLT`, `REACHED_CUSTOMERS`, `BROKEN` (parou numa quebra) ou `EMPTY` (nada ligado).
- `steps`: `CABLE` (com `fiber`, `coordinates` **do pedaço percorrido** e `lengthMeters`), `BOX` (com
  `position` em fusão), `SPLITTER`, `OLT_PORT` e `SERVICE_PORT`. Descendo, a lista traz a **árvore
  inteira** em pré-ordem: cada passo tem `stepId` e `parentStepId` (o passo de onde vem), e o primeiro
  passo de um ramo tem `outputNumber` (a saída do splitter pai). Para desenhar, use todos os passos
  `CABLE`; para listar o tronco, os passos antes do primeiro com `outputNumber`. `attenuationDb`, quando
  presente, é a perda registrada (fusão/conector no passo de caixa; saída do splitter no primeiro passo
  do ramo). No máximo 2.000 passos; além disso, uma quebra `DEPTH_LIMIT`.
- `breaks`: `reason` é `NO_CONNECTION`, `NO_SIGNAL`, `NO_CUSTOMER`, `LOOP` ou `DEPTH_LIMIT`. `at`
  traz a posição do item quebrado; quando o item não tem posição própria, usa a da caixa. `branchOutput`:
  a saída do primeiro splitter onde a quebra aconteceu (ausente no tronco).
- `branches` (descendo, do primeiro splitter): uma entrada por saída, na numeração 1..N, com `status`
  `CUSTOMERS`, `CONNECTED` (ligada, sem cliente ainda), `BROKEN`, `FREE` ou `TRUNCATED` (o limite de passos
  cortou esta saída; rastreie-a à parte). `traceRef` é o id da porta
  do splitter; chame o rastreio com `kind=SPLITTER_PORT` para ver só aquela saída.
- `customers`: todos os clientes alcançados (a árvore inteira, descendo).

Erros: `404` para item inicial inexistente; `400` para `kind` ou `direction` inválidos.

## Impacto de manutenção

Para um cabo, uma caixa, uma OLT ou uma porta PON, lista os clientes que dependem dele, as caixas e OLTs
no caminho deles e os cabos que levam o sinal até eles. Só leitura, sem parâmetros.

- `GET /api/v1/impact/cables/{id}`
- `GET /api/v1/impact/boxes/{id}`
- `GET /api/v1/impact/olts/{id}`
- `GET /api/v1/impact/olt-ports/{id}` (porta PON; `label` como "OLT-1 · placa 1 · porta 3")

Resposta `200`:

- `target`: `kind` (`CABLE`, `BOX`, `OLT` ou `OLT_PORT`), `id`, `label` e `coordinates` (traçado para
  cabo, um ponto para caixa e OLT; a porta PON usa o ponto da OLT).
- `totals`: `customers`, `boxes`, `olts` e `cables` exatos, mesmo quando a lista foi cortada. Caixas e
  OLTs excluem o próprio alvo (a porta PON exclui a OLT dela).
- `cables`: cabos entre o alvo e os clientes, por nome, com `id`, `label` e `coordinates` (traçado). Para
  cabo e caixa, só os que ficam do lado dos clientes (o cabo alvo não entra); para OLT e porta PON, todos
  os do caminho.
- `boxes`: caixas do caminho dos clientes, por nome. Cada uma traz os seus clientes afetados.
- `olts`: OLTs do caminho, exceto a própria.
- `truncated`: `true` quando há mais de 2000 clientes afetados; a lista mostra os 2000 primeiros por nome.

Clientes cancelados não contam. Um cliente conta uma vez, mesmo que o caminho passe por várias caixas.

Erros: `404` para id inexistente; `400` para id que não é UUID.

## Relatórios

- `GET /api/v1/reports/occupancy` (qualquer papel do provedor): ocupação para planilha (RT-21).

```json
{ "oltPorts": [ { "oltId": "…", "oltName": "OLT-1", "location": {"longitude": -46.63, "latitude": -23.55},
    "slotNumber": 1, "portNumber": 1, "status": "OCCUPIED", "customers": 2 } ],
  "ctos": [ { "boxId": "…", "boxName": "CTO-A", "location": {"longitude": -46.62, "latitude": -23.54},
    "ports": 4, "occupied": 2, "free": 2, "unavailable": 0 } ] }
```

`customers` conta os clientes não cancelados cujo caminho até a OLT passa pela porta. Só aparecem CTOs com
portas de atendimento. `unavailable` = reservadas ou com defeito, sem cliente.

## Histórico de alterações

Só `ADMIN` (`403` para os demais). Mostra quem mudou o quê e quando; só leitura (RN-44).

- `GET /api/v1/audit` lista as entradas, da mais recente para a mais antiga. Uma entrada é uma ação (uma
  transação), com o item principal e a quantidade de itens afetados.
- `GET /api/v1/audit/{id}` traz todos os itens da ação.

Filtros de `GET /audit` (todos opcionais):

| Parâmetro | Significado |
|---|---|
| `page` (≥ 0, padrão 0), `size` (1 a 100, padrão 30) | Paginação; a resposta traz `hasMore`. |
| `from`, `to` | Instantes ISO 8601 (`2026-12-01T00:00:00-03:00`); `from` inclusivo, `to` exclusivo. Envie em UTC com `Z` (ou com o `+` codificado como `%2B`): um `+` solto na URL é lido como espaço. |
| `userId` | Quem fez a ação. |
| `action` | `CREATE`, `UPDATE` ou `DELETE` (do item principal). |
| `kind` | Tipo do item principal: `OLT`, `OLT_PORT`, `BOX`, `TRAY`, `SPLICE`, `SPLITTER`, `SPLITTER_PORT`, `SERVICE_PORT`, `CONNECTION`, `CABLE`, `CABLE_ATTACHMENT`, `TUBE`, `FIBER`, `FIBER_END`, `CUSTOMER`, `MEMBERSHIP`. |
| `q` | Busca nos nomes dos itens (e no nome do usuário, para membros), sem diferenciar acento nem maiúscula. |
| `itemId` | Entradas em que algum item tem esse id ou pertence a ele (ex.: id do cabo acha mudanças nas fibras). |

```json
{ "items": [ { "id": "1234", "at": "2026-12-06T15:24:11.147Z",
    "user": { "id": "6f1c…", "name": "Administradora" },
    "main": { "kind": "CABLE", "id": "9a2e…", "label": "CABO-1", "action": "DELETE" },
    "itemCount": 4 } ],
  "hasMore": false }
```

O detalhe (`{id, at, user, items}`) traz, por item: `kind`, `id`, `label`, `action`, `parentId`, `before`,
`after`, `geometry` (GeoJSON, do `before` na exclusão, do `after` nos demais casos; nulo se o item não tem
geometria) e `geometryBefore` (GeoJSON de antes, só numa edição em que a posição ou o traçado mudou; nulo nos
outros casos — é o que permite mostrar onde ficava um item movido). `user` é nulo quando a ação não veio de uma pessoa. `before` é nulo em `CREATE` e `after` em
`DELETE`. As chaves de `before`/`after` usam os nomes do campo da API (`type` da caixa, `role` do cabo, `type` da
conexão, `direction` da porta de splitter, `end` da ponta); o que não tem campo na API fica com o nome da coluna
em camelCase (`terminationAId`, `terminationBId`, `oltPortId`, `splitterPortId`, `servicePortId`, `trayId`,
`connectionId`). Não aparecem `tenant_id`, `created_by`, `created_at` nem a geometria dentro de `before`/`after`.

`label` é o nome do item ou, quando não há nome: "PON 3" (ou "PON 2/3" fora da placa 1), "Tubo 2", "Fibra 14",
"Bandeja 1", "Fusão N", "Splitter 1:8", "Porta N" (ou o rótulo da porta de atendimento), "Conexão", "Ligação N",
"Entrada" e "Saída N" (portas de splitter), "Ponta A" e "Ponta B". Membro mostra o nome atual do usuário.

Erros: `404 "Audit entry not found"` para id inexistente, não numérico ou de outro provedor; `400` para filtro
inválido (`size` fora de 1..100, `page` negativo, `kind`/`action` desconhecido, data malformada).

## Erros

Todas as respostas de erro seguem o formato ProblemDetail (RFC 9457), com
`Content-Type: application/problem+json`.

```json
{
  "title": "Validation failed",
  "status": 400,
  "detail": "Invalid request content.",
  "instance": "/api/v1/boxes",
  "errors": [{ "field": "name", "message": "must not be blank" }]
}
```

As mensagens de validação seguem o idioma da requisição (`Accept-Language`); o `detail` dos
demais erros é sempre em inglês, para facilitar o tratamento no cliente.

| Status | Quando |
|---|---|
| `400` | Payload inválido (`errors` lista os campos), JSON malformado, enum desconhecido ou regra de entrada violada (ex.: splitter maior que a capacidade da CTO). |
| `404` | Id inexistente ou que não pertence ao recurso pai da URL. |
| `409` | Conflito com dados existentes; o `detail` diz qual. |

Principais `409`:

| `detail` | Causa |
|---|---|
| `Cable is not attached to this box` / `...this OLT` | A fibra é de um cabo que não tem o elemento na sua lista. |
| `Fiber end X is not available` | A ponta já está ligada a outra porta, emenda ou conexão. |
| `Fiber is BROKEN and cannot be connected` | Fibra marcada como rompida ou reservada. |
| `Cable has connected fibers` | `DELETE /cables/{id}` com alguma ponta ligada (conectada, ou presa a OLT, splitter, porta de atendimento ou conexão). |
| `Cable has reserved fibers` | `DELETE /cables/{id}` com fibra reservada (fibra rompida não bloqueia). Sem esses dois erros, o cabo sai com os tubos, as fibras e as pontas. |
| `Cable still has fibers connected at a detached element` | Tentativa de tirar da lista um elemento onde o cabo ainda tem ligações. |
| `Fiber can only be cut at a pass-through box inside its piece` | Corte fora de uma caixa de passagem do pedaço (RN-46). |
| `Cut fiber ends are in use` | Desfazer o corte com uma das pontas do corte ligada. |
| `Cable has fibers cut at a box that would leave or move` | Nova lista do cabo tira ou reordena uma caixa com corte. |
| `Fiber is cut; undo the cuts first` | Editar número/cor ou excluir fibra cortada. |
| `Splitter port already feeds a service port` | Saída de splitter já alimenta uma porta de atendimento. |
| `Connectorized splitter outputs do not take fibers` | Saída de splitter conectorizado não recebe fibra. |
| `Only an output can feed another splitter` / `Only an input can be fed` | Ligação entre splitters com as portas trocadas (RN-47). |
| `A splitter cannot feed itself` / `Splitters must be in the same box` | Ligação no mesmo splitter ou entre caixas diferentes. |
| `Splitter port is not free` | Porta com fibra, porta de atendimento ou outra ligação entre splitters. |
| `This link would make a loop` | O splitter de baixo já alimenta o de cima. |
| `Splitter port is linked to another splitter` | Ligar fibra numa porta ligada a outro splitter. |
| `Unbalanced splitters need the share of each output` / `Output shares must have N values` / `Output shares must add up to 100` / `Each output share must be between 0 and 100` / `Balanced splitters take no output shares` | Porcentagens das saídas do splitter (RN-48). |
| `Splitter outputs are in use` | Troca de tipo do splitter (`PUT` com outro `connectorized`) com fibra ou cliente numa saída. |
| `Service port has no optical source` / `Service port is not available` | Cliente em porta sem fonte, ocupada ou reservada. |
| `A cancelled customer cannot use a service port` | Cliente cancelado não pode ser ligado a uma porta. |
| `Tray N is full` | Bandeja sem posição livre. |
| `Position N is already occupied in this tray` | Posição fornecida já está ocupada. |
| `Position N exceeds tray capacity of M` | Posição fornecida fica fora do range 1..M. |
| `... still has ...` | Exclusão bloqueada por dependências (tubos, fibras, fusões, portas, cabos anexados). |
| `A ... with this number already exists ...` | Número duplicado de tubo, fibra, porta ou bandeja. |
| `A PON module with this name already exists` / `The class does not belong to the technology` / `PON module is in use` | Catálogo de módulos da porta PON (RN-49). |
