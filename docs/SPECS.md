# GeoFiber Backend — Especificação

Define **o que** o sistema faz e **quais regras** garante. Convenção: **RN** = regra de negócio, **RT** =
requisito técnico. Mensagens entre aspas são o `detail` exato devolvido pela API.

| Assunto | Onde |
|---|---|
| Payloads e respostas de cada endpoint | Swagger (`/swagger-ui.html`, com `API_DOCS_ENABLED=true`) |
| Guia para quem consome a API | [`API.md`](API.md) |
| Como o código está organizado | [`ARQUITETURA.md`](ARQUITETURA.md) |
| Colocar no ar | [`PUBLICAR.md`](PUBLICAR.md) |

- **Projeto open source**: a API não assume dados fictícios do frontend; toda a rede é cadastrada
  e persistida por ela.

---

## 1. Escopo

### 1.1 O que o backend faz
- Cadastro completo (criar, listar, buscar, editar, excluir) de OLTs, portas PON, cabos, tubos,
  fibras, caixas (CTO/CEO/DIO), bandejas, emendas, conexões por conector, splitters, portas de
  atendimento e clientes, com histórico de situação do cliente.
- Ligações ópticas explícitas entre pontas de fibra e portas, com status calculados.
- Lista ordenada dos elementos por onde cada cabo passa.
- Leituras agregadas para o frontend (RT-10), importação de rede (RT-11), rastreio da fibra (RT-12) e
  impacto de manutenção (RT-13).
- Autenticação, papéis por provedor e vários provedores isolados (RT-14…RT-17); demonstração sem
  cadastro (RT-18, RT-19).
- Erros padronizados (ProblemDetail, RFC 9457) e documentação OpenAPI.
- Testes de integração contra PostGIS real.

### 1.2 Fora do escopo (por enquanto)
- Paginação e busca por área do mapa.
- Cálculo de orçamento de potência / atenuação de ponta a ponta.
- Validação geométrica entre o traçado do cabo e a posição das caixas.
- Dedução de ligações por proximidade no mapa (**anti-objetivo**: continuidade é sempre declarada).

---

## 2. Modelo de domínio

```
OLT ─< porta PON
Cabo ─< tubo loose ─< fibra (um ou mais pedaços, se cortada) ─< ponta (A, B)
Cabo ─< elemento do cabo (START, PASS_THROUGH*, END) → caixa | OLT
Caixa ─< bandeja ─< emenda (FUSION)
Caixa ─< conexão (CONNECTOR)
Caixa ─< splitter ─< porta de splitter (1 entrada, N saídas)
CTO ─< porta de atendimento ─ cliente
```

| Entidade | Atributos principais | Enums |
|---|---|---|
| OLT | nome, modelo, localização (Point) | `InfrastructureStatus`: PLANNED, INSTALLED, ACTIVE, DAMAGED, DEACTIVATED |
| Porta PON | slot, porta, status | `PortStatus`: FREE, OCCUPIED, RESERVED, FAULTY |
| Cabo | nome, função, traçado (LineString), capacidade de fibras, comprimento (m) | `CableRole`: BACKBONE, FEEDER, DISTRIBUTION, DROP, INTERCONNECTION |
| Tubo loose | número, capacidade, cor | `OpticalColor` (12 cores ABNT/TIA) |
| Fibra | número no tubo, número absoluto, cor, status, caixas de início e fim do pedaço (fibra cortada) | `FiberStatus`: AVAILABLE, OCCUPIED, BROKEN, RESERVED |
| Ponta de fibra | A ou B, status, porta ligada | `FiberEnd`: A, B · `TerminationStatus`: AVAILABLE, CONNECTED, BROKEN, RESERVED |
| Caixa | nome, tipo, localização, `powerCapacity`, `trayCapacity` | `BoxType`: CTO, CEO, DIO |
| Bandeja | número, capacidade (posições) | — |
| Emenda / Conexão | duas pontas, caixa, atenuação (dB); emenda tem bandeja e posição | `OpticalConnectionType`: FUSION, CONNECTOR |
| Splitter | razão, balanceado | `SplitterRatio`: 1:2, 1:4, 1:8, 1:16, 1:32, 1:64 |
| Porta de splitter | número, direção, atenuação, status | `PortDirection`: INPUT, OUTPUT |
| Porta de atendimento | número, rótulo, status, fonte óptica | — |
| Cliente | nome, código de contrato (único), endereço, localização, situação | `CustomerStatus`: ACTIVE, BLOCKED, CANCELLED |
| Histórico do cliente | situação, porta de atendimento, data da mudança | — |

Todos os ativos de rede (OLT, cabo, caixa) compartilham nome, descrição, UUID e status de uso
(`NetworkAssetEntity`, superclasse sem tabela). Coordenadas em WGS 84 (SRID 4326), sempre
**longitude antes de latitude**.

---

## 3. Regras de negócio

### 3.1 Pontas de fibra (fonte única das ligações)
- **RN-01** Toda fibra nasce com exatamente duas pontas: **A** (lado da OLT) e **B** (lado do
  cliente). Garantido no banco por trigger diferido.
- **RN-02** A ligação entre fibra e porta (OLT, splitter, atendimento) é gravada **somente** na
  ponta. Nenhuma porta guarda a fibra.
- **RN-03** Uma ponta participa de no máximo uma ligação. Senão: `409 "Fiber end X is not available"`.
- **RN-04** Fibra BROKEN ou RESERVED não pode ser ligada: `409 "Fiber is BROKEN and cannot be connected"`.
- **RN-05** Status da fibra é automático: OCCUPIED se alguma ponta está ligada, AVAILABLE ao
  liberar todas. BROKEN/RESERVED são definidos manualmente (RN-33).
- **RN-06** Pontas padrão quando `fiberEnd` não é informado:

  | Ligação | Ponta |
  |---|---|
  | Porta de OLT | A |
  | Entrada de splitter | B |
  | Saída de splitter | A |
  | Porta de atendimento | B |
  | Emenda: entrada / saída | B / A |
  | Conexão por conector | obrigatória |

### 3.2 Elementos do cabo
- **RN-07** A lista é ordenada: um `START`, zero ou mais `PASS_THROUGH`, um `END`.
  Erros (400): `"A cable needs a START and an END element"`,
  `"Attachments must be START, then PASS_THROUGH elements, then END"`.
- **RN-08** Cada elemento referencia exatamente uma caixa **ou** uma OLT:
  `400 "Each attachment must reference exactly one of boxId or oltId"`.
- **RN-09** Um elemento aparece uma única vez no cabo: `400 "An element can appear only once in the cable"`.
- **RN-10** A lista é substituída por inteiro (`PUT`). Remover um elemento onde o cabo ainda tem
  fibras ligadas (porta, emenda, conexão ou porta de atendimento) é bloqueado e a lista não muda:
  `409 "Cable still has fibers connected at a detached element"`.
- **RN-11** Uma fibra só pode ser ligada numa caixa ou OLT presente na lista do seu cabo:
  `409 "Cable is not attached to this box"` / `"Cable is not attached to this OLT"`.

### 3.3 Cabos, tubos e fibras
- **RN-12** A soma das capacidades dos tubos não ultrapassa a capacidade do cabo:
  `400 "Tube capacities exceed the cable fiber capacity of N"`.
- **RN-13** O número da fibra no tubo não ultrapassa a capacidade do tubo, e o número absoluto
  não ultrapassa a do cabo: `400 "Fiber number exceeds its cable or tube capacity"`.
- **RN-14** Números de tubo (por cabo) e de fibra (por tubo e por cabo) são únicos: `409` com
  mensagem nomeando o recurso.
- **RN-15** O comprimento do cabo é calculado pelo PostGIS a partir do traçado (metros, geodésico).
- **RN-37** `POST /cables/{id}/structure` cria vários tubos e preenche cada um até a capacidade,
  numa única transação. Fibras recebem as cores ABNT na ordem do enum (verde, amarelo, branco,
  azul, vermelho, violeta, marrom, rosa, preto, cinza, laranja, turquesa; recomeça a cada 12) e
  numeração absoluta contínua após as fibras já existentes no cabo. Qualquer violação de RN-12 a
  RN-14 desfaz a operação inteira. Lista vazia: 400.
- **RN-46 Sangria (fibra cortada numa caixa de passagem).** `POST /fibers/{fiberId}/cuts` com `{boxId}`
  corta a fibra numa caixa onde o cabo é `PASS_THROUGH`. A fibra vira dois registros ("pedaços") do mesmo
  cabo, tubo, número e cor, cada um com as pontas A e B; `startBoxId`/`endBoxId` dizem de onde a onde vai
  o pedaço (nulo = início ou fim do cabo). Resposta `201` com `before` (a fibra, agora até a caixa) e
  `after` (o pedaço novo, da caixa em diante).
  - A ponta B da fibra passa para o pedaço novo, com a ligação que tiver (as ligações do fim do cabo
    seguem com o pedaço que chega lá). Exceção: se ela já está ligada na própria caixa do corte, fica com
    o primeiro pedaço. As pontas que faltam nascem livres na caixa do corte.
  - Recusas (`409`): caixa que não é passagem do cabo ou fora do pedaço (início e fim do pedaço não
    contam) → `"Fiber can only be cut at a pass-through box inside its piece"`; fibra rompida ou
    reservada → `"Fiber is BROKEN and cannot be cut"` / `"...RESERVED..."`.
  - Vários cortes na mesma fibra, em caixas diferentes, dividem o pedaço que passa pela caixa.
  - `DELETE /fibers/{fiberId}/cuts/{boxId}` (qualquer um dos dois pedaços) junta os pedaços de volta, se a
    ponta B do primeiro e a ponta A do segundo estão livres: senão `409 "Cut fiber ends are in use"`;
    sem corte na caixa: `404 "Fiber is not cut at this box"`.
  - Enquanto houver corte: trocar a lista do cabo (RN-10) precisa manter as caixas de corte como
    passagem e na mesma ordem entre si (`409 "Cable has fibers cut at a box that would leave or move"`);
    editar número/cor ou excluir a fibra é recusado (`409 "Fiber is cut; undo the cuts first"`). A
    situação (RN-33) vale por pedaço.
  - `GET /cables/{id}/fibers?boxId=` traz só os pedaços que passam pela caixa (a do corte, os dois).

### 3.4 Caixas, bandejas e emendas
- **RN-16** `trayCapacity` limita o número da bandeja: `400 "Box supports at most N trays"`.
- **RN-17** Emenda exige bandeja existente. Se `positionNumber` for fornecido, ocupa aquela posição
  (validação: dentro do range 1..capacity e disponível); se omitido, ocupa a **menor posição livre**.
  Sem posição livre: `409 "Tray N is full"`. Posição ocupada: `409 "Position N is already occupied in this tray"`.
  Posição fora do range: `400 "Position N exceeds tray capacity of M"`.
- **RN-18** Emenda liga duas fibras diferentes: `400 "Input and output fibers must be different"`.
- **RN-19** Excluir uma emenda libera as duas pontas.

### 3.5 Conexões por conector
- **RN-20** Liga duas pontas de fibras diferentes dentro de uma caixa:
  `400 "A connection must join two different fibers"`.
- **RN-21** O endpoint de conexões lista e remove só conexões CONNECTOR. Fusões são removidas
  pela emenda: `409 "Fusions are removed through the splice endpoint"`.

### 3.6 Splitters
- **RN-22** A porta 1 é a entrada; as portas 2..N+1 são as saídas (N = razão).
- **RN-23** A razão é imutável: `400 "Splitter ratio cannot be changed"`. Só `balanced` (com as porcentagens,
  RN-48) e `connectorized` (RN-24) são editáveis.
- **RN-24** Splitter **conectorizado** (`connectorized`, só em CTO; padrão `true` em CTO e `false` nas
  demais) gera uma porta de atendimento por saída, numeradas após a maior existente. Se não couberem em
  `powerCapacity`, nada é criado: `400 "Box supports at most N service ports"`. Fora de CTO:
  `400 "Only CTO boxes have service ports"`. Sem `connectorized` no pedido, vale o antigo
  `createServicePorts` (mesmo padrão); com ele, `createServicePorts` é ignorado. No `PUT`, sem o campo o
  tipo fica; com outro valor, troca só se nenhuma saída tiver fibra nem cliente (senão
  `409 "Splitter outputs are in use"`; fibra na entrada não impede). Virar conectorizado cria as portas
  de atendimento (mesmas regras da criação); deixar de ser apaga as portas de atendimento das saídas e
  libera as saídas. A resposta sempre traz `connectorized`; na migração V13, splitters antigos ficaram
  conectorizados se alguma saída alimentava uma porta de atendimento.
- **RN-25** Saída que alimenta uma porta de atendimento não recebe fibra:
  `409 "Splitter port already feeds a service port"`. Saída de splitter conectorizado também não, mesmo
  sem porta de atendimento (ex.: a porta foi excluída): `409 "Connectorized splitter outputs do not take
  fibers"`. A entrada recebe fibra normalmente.
- **RN-47 Splitter ligado em splitter (derivação).** `PUT /splitters/{splitterId}/ports/{outputPortId}/feed`
  com `{inputPortId, attenuationDb?}` liga a saída à entrada de outro splitter da mesma caixa, sem fibra
  entre os dois; responde `200` com a porta de saída. `DELETE` no mesmo caminho desfaz (`204`; sem ligação:
  `404`). A ligação fica guardada na entrada (`fed_by_port_id`, `feed_attenuation_db`) e aparece nas duas
  portas como `linkedPortId` e `linkAttenuationDb`. As duas portas ficam `OCCUPIED`; ao desfazer, `FREE`
  (`FAULTY` continua).
  - Recusas (`409`): porta de cima que não é saída → `"Only an output can feed another splitter"`; saída de
    splitter conectorizado → `"Connectorized splitter outputs do not take fibers"`; porta de baixo que não é
    entrada → `"Only an input can be fed"`; mesmo splitter → `"A splitter cannot feed itself"`; caixas
    diferentes → `"Splitters must be in the same box"`; saída com fibra, porta de atendimento ou já ligada,
    ou entrada com fibra ou já alimentada → `"Splitter port is not free"`; ciclo (o splitter de baixo já
    alimenta, direta ou indiretamente, o de cima) → `"This link would make a loop"`.
  - Ligar fibra numa porta com ligação entre splitters: `409 "Splitter port is linked to another
    splitter"`. Trocar o tipo para conectorizado conta a saída ligada como "em uso" (RN-24).
  - Excluir um splitter desfaz as ligações dele; a porta do outro lado volta a `FREE`. A ligação não
    bloqueia a exclusão.
- **RN-48 Porcentagem das saídas e perda padrão.** O splitter **desbalanceado** guarda a porcentagem do
  sinal que sai por cada saída (`sharePercent` na porta, coluna `share_percent`); o balanceado não guarda
  (todas iguais).
  - Pedido: `outputShares`, uma porcentagem por saída, na ordem 1..N. Ao criar desbalanceado é obrigatório,
    e também no `PUT` que troca de balanceado para desbalanceado; no `PUT` de um desbalanceado, ausente
    mantém as atuais e presente substitui. Voltar a balanceado apaga as porcentagens.
  - Recusas (`400`): desbalanceado sem porcentagens quando obrigatórias →
    `"Unbalanced splitters need the share of each output"`; quantidade diferente do número de saídas →
    `"Output shares must have N values"`; valor fora de (0, 100) → `"Each output share must be between 0
    and 100"`; soma fora de 100 ± 0,5 → `"Output shares must add up to 100"`; porcentagens num balanceado →
    `"Balanced splitters take no output shares"`.
  - A resposta de cada saída traz `sharePercent` e `defaultAttenuationDb`, a perda padrão em dB com duas
    casas: no balanceado, pela tabela (1:2 3,7 · 1:4 7,3 · 1:8 10,5 · 1:16 13,7 · 1:32 17,1 · 1:64 20,5); no
    desbalanceado, `10·log10(100 / porcentagem) + 0,5` (10% → 10,5; 90% → 0,96). A entrada traz os dois
    nulos. A perda gravada na porta (`attenuationDb`, do fabricante) vence o padrão.
  - Desbalanceados cadastrados antes desta regra ficam sem porcentagens (`sharePercent` e
    `defaultAttenuationDb` nulos nas saídas) até alguém informá-las pelo `PUT`.

### 3.7 Portas de atendimento (só em CTO)
- **RN-26** Existem apenas em CTO: `400 "Only CTO boxes have service ports"`. Uma CTO com portas
  de atendimento não muda de tipo: `409 "Box has service ports and must remain a CTO"`.
- **RN-27** Numeradas de 1 até `powerCapacity`; número único por caixa.
- **RN-28** A fonte óptica é **uma** saída de splitter da mesma caixa **ou** uma ponta de fibra,
  nunca as duas (verificado no serviço e por trigger no banco):
  - `400 "A service port takes either a splitter port or a fiber, not both"`
  - `400 "Splitter port must be an output of a splitter in this box"`
  - `409 "Splitter port already feeds a fiber"` / `"Splitter port already feeds a service port"`
- **RN-29** A fonte pode ser trocada (fibra ↔ splitter) mesmo com cliente ligado; a fonte
  anterior é liberada. Deixar sem fonte uma porta com cliente: `409 "Service port is serving a customer"`.
- **RN-30** Excluir porta com cliente: `409 "Service port is serving a customer"`.

### 3.8 Clientes
- **RN-31** O cliente é ligado a uma porta de atendimento (opcional). A porta precisa ter fonte
  óptica e estar livre: `409 "Service port has no optical source"` / `"Service port is not available"`.
- **RN-32** Mudar o cliente de porta libera a porta anterior. O código de contrato é único.
- **RN-35** Situação do cliente (padrão ACTIVE):
  - **BLOCKED**: serviço suspenso; o cliente continua ocupando a porta.
  - **CANCELLED**: a porta é liberada e o cliente continua cadastrado. Ligar um cliente cancelado
    a uma porta: `409 "A cancelled customer cannot use a service port"`. Para religar, volte a ACTIVE
    ou BLOCKED informando a porta.
- **RN-36** Toda mudança de situação ou de porta grava uma linha no histórico do cliente (situação,
  porta daquele momento, data), consultado em `GET /customers/{id}/history`. Encerrar contrato é
  sempre CANCELLED; `DELETE` existe só para cadastro feito por engano e apaga o histórico junto.

### 3.9 Status manuais
- **RN-33** `PUT /tubes/{tubeId}/fibers/{fiberId}/status` aceita AVAILABLE, BROKEN, RESERVED,
  apenas com a fibra desconectada (`409 "Fiber is connected"`). OCCUPIED é rejeitado:
  `400 "OCCUPIED is set automatically by connections"`.
- **RN-34** Portas (OLT, splitter, atendimento) aceitam FREE, RESERVED, FAULTY no campo `status`;
  OCCUPIED é aplicado automaticamente quando há ligação. **FAULTY vale mesmo com ligação**: uma
  porta de atendimento com defeito mantém o cliente; ao ser reparada (status FREE ou vazio) volta a
  OCCUPIED. Porta FAULTY continua FAULTY quando o cliente sai e não aceita cliente novo.

### 3.10 Edição e exclusão com dependências
Capacidades não podem ficar abaixo do que já está em uso (400) e exclusões são bloqueadas
enquanto houver dependentes (409). Nada é apagado em cascata, exceto a lista de elementos do
cabo, as portas de atendimento geradas por um splitter excluído e, ao excluir um cabo, os tubos, as
fibras livres e as pontas delas (tudo na mesma transação).

| Recurso | Edição bloqueada (400) | Exclusão bloqueada (409) |
|---|---|---|
| Cabo | `"Cable fiber capacity is below the total capacity of its tubes"` | `"Cable has connected fibers"` (alguma ponta `CONNECTED` ou ligada a OLT, splitter, porta de atendimento ou conexão); `"Cable has reserved fibers"` (fibra `RESERVED`; `BROKEN` não bloqueia) |
| Tubo | `"Tube capacity is below its highest fiber number"` | `"Tube still has fibers"` |
| Fibra | número além da capacidade (RN-13) | `"Fiber is connected"` |
| Caixa | `powerCapacity` abaixo da maior porta de atendimento; `"Box has trays numbered above the new tray capacity"` | `"Box still has splitters, trays, service ports, connections or attached cables"` |
| Bandeja | `"Tray capacity is below its highest used position"` | `"Tray still has splices"` |
| Splitter | RN-23 | `"Splitter still has connections"` (porta com fibra ou porta de atendimento com cliente; ligação com outro splitter não bloqueia, RN-47) |
| OLT | — | `"OLT still has ports or attached cables"` |
| Porta PON | — | `"OLT port is connected"` |
| Porta de atendimento | RN-29 | RN-30 |

### 3.11 Demonstração
- **RN-38** Com `DEMO_ENABLED=true`, qualquer visitante abre uma demonstração sem cadastro
  (`POST /demo/sessions`): um provedor `SANDBOX` chamado "Demonstração", com `expires_at` = agora + **24 h**,
  um visitante `visitante-<8 hex>@demo.geofiber` (nome "Visitante", senha aleatória que ninguém conhece,
  papel `ADMIN`) e uma rede de exemplo pronta (OLT, caixas, cabos, fibras, emendas, splitters e clientes).
  A resposta é a do login (access token + cookie de refresh). Desligada → `404`.
- **RN-39** Limites: **5 demonstrações por endereço por hora** → `429 "Muitas demonstrações abertas deste
  endereço. Espere uma hora e tente de novo."`; **50 demonstrações ativas** (não vencidas) →
  `503 "A demonstração está cheia agora. Tente de novo mais tarde."`.
- **RN-40** O sandbox vencido deixa de valer na hora (o filtro JWT responde `401`, RT-16) e é apagado pela
  limpeza (RT-19). Cada visitante só enxerga o próprio sandbox (RT-16). Em demonstração não se cadastra
  e-mail que já existe (RT-17).
- **RN-41** Conta criada numa demonstração não vira conta de provedor de verdade: cadastrar num provedor
  `STANDARD` (por `/users`, pela equipe da plataforma ou ao criar provedor) um e-mail que já existe, mas que
  não tem vínculo com nenhum provedor `STANDARD` (só demonstrações ou nenhum) e não é dono da plataforma →
  `409 "Este e-mail é de uma conta de demonstração. Use outro e-mail."`. Sem isso, um visitante anônimo
  cadastraria no sandbox o e-mail de outra pessoa com uma senha que ele conhece e tomaria a conta quando um
  provedor a vinculasse (o vínculo mantém a senha). Quem já está num provedor de verdade continua sendo só
  vinculado.
- **RN-42** "Começar de novo": `POST /demo/sessions` com o token de um visitante (provedor atual `SANDBOX`, do
  qual ele é membro) abre a nova demonstração e, **depois** que ela abriu, apaga a anterior (RT-19
  `DemoCleanup.remove`; uma falha nisso só é registrada e não derruba a nova sessão). Sem token ou com token
  de provedor `STANDARD`: nada é apagado.

### 3.12 Papéis

- **RN-43** O papel é por provedor (`tenant_membership.role`) e o administrador o escolhe:

  | Papel | Vê a rede, rastreia, consulta impacto | Cria, altera e exclui na rede | Gerencia a equipe (`/users`) |
  |---|---|---|---|
  | `ADMIN` | ✓ | ✓ | ✓ |
  | `MEMBER` | ✓ | ✓ | — |
  | `VIEWER` | ✓ | — | — |

  Qualquer `ADMIN` ou `MEMBER` altera o que outra pessoa criou, inclusive quem foi desativado (RT-15).

### 3.13 Histórico de alterações

- **RN-44** O provedor tem um histórico do que mudou na rede, consultado só pelo `ADMIN` (`GET /audit`,
  `GET /audit/{id}`; `MEMBER` e `VIEWER` recebem `403`):
  - **O que entra:** criar, alterar e excluir OLTs, portas PON, caixas, bandejas, fusões, splitters, portas
    de splitter, portas de atendimento, conexões, cabos, ligações do cabo, tubos, fibras, pontas de fibra,
    clientes e membros do provedor.
  - **Uma ação = uma entrada:** tudo o que muda na mesma transação (ex.: excluir um cabo apaga também tubos,
    fibras e pontas; uma importação KML cria dezenas de itens) aparece como uma entrada só, com o item
    principal (o de maior nível, o primeiro da ordem: OLT, caixa, cabo, cliente, membro, depois porta PON, bandeja, splitter,
    porta de atendimento, conexão, fusão, tubo, fibra, ligação, porta de splitter, ponta) e a contagem de
    itens. Linha criada e excluída na mesma ação conta como `CREATE`, sem `before` nem `after`.
  - **Só consulta:** não há como restaurar nem editar o histórico pela API.
  - **Sem registro:** UPDATE que não muda nada; operações sem provedor no token; semeadura da demonstração,
    "Começar de novo" (RN-42) e adoção de linhas antigas (RT-20).
- **RN-45** Qualquer pessoa com sessão troca a própria senha (`PUT /auth/password`), informando a atual
  (`400 "A senha atual não confere."`) e a nova (mínimo de 8 caracteres). A troca encerra todas as
  sessões da pessoa e devolve um par novo para a sessão que pediu, no mesmo provedor.

### 3.14 Módulo da porta PON
- **RN-49** Cada provedor tem um **catálogo de módulos (SFP)** da porta PON (`/pon-modules`): nome, tecnologia
  (`GPON`, `XGS_PON`), classe (`B_PLUS`, `C_PLUS`, `C_PLUS_PLUS` do GPON; `N1`, `N2`, `E1` do XGS-PON),
  potência de saída (`txPowerDbm`, de −10 a 15) e sensibilidade da ONU da mesma classe
  (`onuSensitivityDbm`, de −40 a −10).
  - **Catálogo inicial:** na primeira leitura (`GET /pon-modules`) o provedor ganha as classes genéricas, uma
    vez só (`tenant.pon_modules_seeded`): GPON B+ (+1,5 / −27), C+ (+3 / −30), C++ (+6 / −30); XGS-PON N1
    (+2 / −28), N2 (+4 / −28), E1 (+6 / −28). A potência é a **mínima** da classe (conservador: o sinal
    calculado não fica melhor que o real). Excluídas, não voltam.
  - **Escrita só do `ADMIN`** (`POST`, `PUT`, `DELETE`); todos leem. A lista traz `portCount` (portas que usam
    o módulo).
  - Recusas: nome repetido no provedor (sem diferenciar maiúsculas) → `409 "A PON module with this name already
    exists"`; classe de outra tecnologia → `400 "The class does not belong to the technology"`; excluir módulo
    usado por alguma porta → `409 "PON module is in use"`; módulo de outro provedor → `404 "PON module not found"`.
  - **Módulo de cada porta:** `PUT /olts/{oltId}/ports/{portId}/module` com `{"ponModuleId": ...}` (nulo tira) e,
    em lote, `PUT /olts/{oltId}/ports/module` com `{"ponModuleId": ..., "slotNumber": 1}` (sem `slotNumber`, todas
    as portas da OLT; devolve as portas alteradas). A fibra e a situação da porta não mudam, e o `PUT` da porta
    (`OltPortRequest`) não mexe no módulo. A porta responde `ponModuleId` e `ponModuleName`.
  - O catálogo fica fora do histórico de alterações; a troca do módulo de uma porta aparece nele (`ponModuleId`).

---

## 4. Requisitos técnicos

- **RT-01 API REST** sob `/api/v1`, JSON. Recursos filhos aninhados no pai
  (`/cables/{id}/tubes`, `/boxes/{id}/splitters` …); id de outro pai devolve 404.
- **RT-02 Erros** sempre em ProblemDetail (`application/problem+json`):
  - 400 com lista `errors[{field, message}]` em validação de payload; também JSON malformado e
    enum desconhecido.
  - 404 para recurso inexistente (`"Box not found"` …).
  - 409 para violação de unicidade/constraint, com mensagem por nome de constraint
    (`ConstraintMessages`) ou genérica.
  - 500 para erro inesperado, sem expor detalhes internos.
  - O `detail` é em inglês; mensagens de validação seguem `Accept-Language`.
- **RT-03 Persistência:** schema evolui só por migrações Flyway (V1 em diante); migrações aplicadas nunca
  são editadas. Hibernate em `ddl-auto=validate`; `open-in-view=false`. Migração que altera tabela com
  dados não faz `UPDATE` seguido de `ALTER TABLE` em `fiber`/`fiber_termination` (os triggers adiados
  ficam pendentes e o `ALTER` falha); `TenantMigrationUpgradeIT` migra um banco V10 com rede até a atual.
- **RT-04 Integridade no banco** (além do serviço): unicidades de numeração, CHECKs de enums e de
  "uma única porta por ponta", trigger diferido de duas pontas por fibra, trigger de fonte única
  da porta de atendimento, `termination_a_id < termination_b_id` em `optical_connection`.
- **RT-05 Geometria:** PostGIS, SRID 4326 (Point para OLT/caixa/cliente, LineString para cabo).
- **RT-06 Documentação:** OpenAPI em `/v3/api-docs` e Swagger UI em `/swagger-ui.html`, com tags e
  resumos em português; guia em `docs/API.md`. Desligados por padrão: só respondem com
  `API_DOCS_ENABLED=true` (máquina de desenvolvimento); em produção, `404`.
- **RT-07 Testes:** `./gradlew test`. Integração com Testcontainers (`postgis/postgis:18-3.7`),
  tabelas truncadas após cada teste; o banco local não é tocado.
- **RT-08 Transações:** cada operação de escrita é atômica; falha de regra no meio da operação
  desfaz tudo (ex.: splitter sem capacidade não deixa splitter nem portas).
- **RT-09 CORS:** liberado em `/api/**` para as origens de `geofiber.cors.allowed-origins`
  (variável `CORS_ALLOWED_ORIGINS`, padrão `http://localhost:4200`); outras origens recebem 403
  no preflight. Header `Location` exposto.
- **RT-10 Leituras agregadas para o frontend** (consultas em lote, sem N+1):
  - `GET /boxes/{id}/overview`: caixa, cabos anexados, bandejas, emendas, splitters, portas de
    atendimento, conexões e clientes.
  - `GET /boxes/{id}/cables` e `GET /olts/{id}/cables`: cabos anexados com o papel do elemento.
  - `GET /cables/{id}/fibers`: fibras com tubo, status e a ligação de cada ponta (tipo, id,
    elemento e, em fusão/conector, a fibra do outro lado).
- **RT-11 Importação de rede** (`POST /imports/network`): o front envia uma lista pronta (caixas,
  OLTs, cabos e pontas). O backend não lê arquivo e grava tudo numa transação: qualquer falha
  desfaz a importação inteira. Não apaga nada e não cria fibra, tubo, fusão, splitter, porta ou
  cliente. Limites: até 10.000 itens (`400 "Import exceeds 10000 items"`).
  - Duplicado: `CREATE` de caixa ou OLT cujo tipo e nome normalizado já existem na rede, ou
    repetidos na própria importação → `409 "Import has elements that already exist"`. Cabos não
    entram nesta regra.
  - Nome normalizado: sem acento, minúsculas, `-` e `_` viram espaço, pontas aparadas.
  - `RESHAPE` de cabo com alguma ponta de fibra ligada (porta, splitter, atendimento ou conexão
    óptica, inclusive fusão) → `409 "Cable has connected fibers and cannot be reshaped"`.
  - Pontas `start`/`end` do cabo: `ref` (elemento `CREATE` desta importação), `boxId` ou `oltId`
    (existentes). Cabo `CREATE` sem ponta fica sem ligação física. Não cria `PASS_THROUGH`.
- **RT-12 Rastreio da fibra** (`GET /trace/{kind}/{id}?direction=UPSTREAM|DOWNSTREAM`): só leitura.
  Anda pela cadeia fibra → ligação (porta, conexão óptica ou nada) e para em OLT, cliente ou quebra.
  Cada ponta tem uma única ligação, então só há escolha na entrada de splitter: a descida **segue por
  todas as saídas** e devolve a árvore inteira (2026-12-07). `steps` vem em pré-ordem (tronco, depois
  cada saída em ordem, recursivamente); cada passo tem `stepId` (índice na lista) e `parentStepId` (o
  passo de onde vem; ausente no primeiro e nos ramos de um splitter de partida); o primeiro passo de
  um ramo tem `outputNumber` (saída 1..N do splitter pai). `customers` são todos os clientes da
  árvore. `branches` resume as saídas do **primeiro** splitter da descida. Subida: uma cadeia.
  Limites: cada ponto é visitado uma vez (`LOOP`) e a resposta tem no máximo
  `geofiber.trace.max-steps` passos (padrão 2.000); passar dele registra **uma** quebra `DEPTH_LIMIT`.
  - Passo de cabo: `coordinates` é **só o pedaço percorrido**, entre os pontos do traçado mais
    próximos do lugar onde o sinal entra na fibra e de onde sai (o lugar de cada ponta é a regra da
    posição de quebra, abaixo; sem nenhum, a extremidade do traçado do lado da ponta), na ordem da
    caminhada; `lengthMeters` é o comprimento geodésico do pedaço. Pedaço vazio (os dois lugares
    caem no mesmo ponto, ou o cabo não tem traçado): sem `coordinates` nem `lengthMeters`.
  - `attenuationDb`: a perda registrada da fusão/conector no passo de caixa e a da saída do splitter
    no primeiro passo do ramo; ausente quando não registrada (nada é estimado aqui).
  - Situação de cada saída em `branches`: `CUSTOMERS` (alcança cliente), `BROKEN` (quebra que não seja
    `NO_CUSTOMER`), `CONNECTED` (passa por algum cabo, sem cliente ainda), `FREE`, ou `TRUNCATED`
    quando o limite de passos foi atingido nela ou antes dela (a contagem não é final: rastreie a saída).
  - Quebra dentro de uma saída do primeiro splitter leva `branchOutput` (o número da saída); no tronco,
    ausente. Assim quem mostra a árvore separa o que parou no tronco do que já está resumido por saída.
  - O impacto usa a mesma travessia sem calcular o pedaço de cabo (não precisa do traçado).
  - Partida por caixa: a primeira entrada de splitter ligada a uma fibra; sem ela, a primeira
    conexão da caixa; sem nada, `EMPTY`.
  - Saída de splitter sem cliente, com porta de atendimento vazia, conta como `NO_CUSTOMER` no
    caminho e como `FREE` no resumo (não é quebra de rede, e não passou por cabo).
  - Posição de quebra: o equipamento onde a ponta está ligada; ponta sem ligação usa o elemento de
    início (A) ou de fim (B) do cabo.
- **RT-13 Impacto de manutenção** (`GET /impact/cables/{id}`, `/impact/boxes/{id}`, `/impact/olts/{id}`,
  `/impact/olt-ports/{id}`): só leitura. Um cliente depende do item quando o caminho UPSTREAM dele (o
  mesmo do RT-12) passa por ele: cabo pelo trecho de fibra; caixa por qualquer elemento dentro dela
  (incluindo a porta de atendimento do cliente); OLT por qualquer porta PON; porta PON por ela mesma.
  Cliente cancelado não conta. Sem rota alternativa. Um cliente conta uma vez. `totals` são exatos; a
  lista de clientes para em 2000 (`truncated`). **Cabos afetados** (`cables`, com o traçado): os que
  ficam entre o alvo e os clientes, na ordem do caminho — para cabo e caixa, só os atravessados antes de
  chegar ao alvo (o próprio cabo alvo não entra); para OLT e porta PON, todos os do caminho.
- **RT-14 Autenticação e papéis** (`/api/v1/auth/*`, `/api/v1/users/*`): access token JWT (HS256,
  15 min) no header `Authorization: Bearer`. Refresh token opaco de 14 dias em cookie
  `geofiber_refresh` (HttpOnly, Secure, SameSite=Strict, Path=/api/v1/auth); no banco fica só o
  SHA-256, e cada uso rotaciona o token. Reuso de refresh revogado derruba todas as sessões do
  usuário. Login com mensagem única para e-mail inexistente e senha errada. Papéis `ADMIN`,
  `MEMBER` e `VIEWER` (RN-43); só `ADMIN` cria, desativa e redefine a senha de usuários. Desativar ou redefinir senha
  revoga as sessões de refresh; o access token atual vale até expirar (no máximo 15 min). Senha com
  pelo menos 8 caracteres. Admin não desativa a própria conta (`409`). Na primeira subida, sem
  usuários, o administrador é criado a partir de `ADMIN_EMAIL`/`ADMIN_PASSWORD`/`ADMIN_NAME`.
  Limite de login (`LoginAttemptLimiter`, em memória, por instância): 5 senhas erradas em 15 min
  para o mesmo e-mail e endereço de origem bloqueiam esse par por 15 min → `429` com `Retry-After`
  (segundos) e `detail` "Muitas tentativas de entrar. Espere 15 minutos e tente de novo.". Login
  certo zera a contagem. Atrás de proxy reverso, `server.forward-headers-strategy=native` para usar o
  IP do cliente.
- **RT-15 Rede do provedor e papéis** (2026-12-05; substitui "dono por criador"): a rede é do provedor,
  não de quem criou. Caixa, cabo, OLT e cliente continuam guardando o criador (`created_by`), só como
  histórico. A regra fica no `SecurityConfig`, pelo método HTTP: `GET` vale para `ADMIN`, `MEMBER` e
  `VIEWER`; `POST`/`PUT`/`PATCH`/`DELETE` só para `ADMIN` e `MEMBER` (toda leitura da rede é `GET`, inclusive
  rastreio e impacto). `POST /auth/switch-tenant` vale para os três papéis. O `403` de um `VIEWER` nas rotas
  da rede leva o detalhe `"Seu acesso é só para consultar a rede."` (`JsonAuthErrors`); em `/users` e
  `/platform/**` continua `"Acesso negado."`. O importador de rede move e remodela elementos de qualquer pessoa.
- **RT-16 Vários provedores (multi-tenant)**: cada provedor (`tenant`) tem a própria rede; as 16
  tabelas de rede têm `tenant_id`. Um usuário pode estar em vários provedores (`tenant_membership`, com
  papel ADMIN/MEMBER/VIEWER e situação **por provedor**). O token leva `tid` (provedor), `role` (papel nele) e
  `pa` (dono da plataforma). Isolamento em duas barreiras:
  1. Hibernate `@TenantId` (`TenantOwnedEntity`): toda consulta JPA filtra e todo insert grava o
     provedor do `TenantContext` (preenchido pelo filtro JWT).
  2. Row Level Security no PostgreSQL (V12): `TenantAwareTransactionManager` roda
     `set_config('app.tenant_id', …, true)` e `SET LOCAL ROLE geofiber_tenant` no início de cada
     transação (local à transação, compatível com o pooler de sessão). Política
     `tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid`, com `FORCE`; sem provedor
     na transação, nada aparece. SQL nativo também é filtrado.
  - O filtro confere a cada requisição: usuário ativo, vínculo ativo, provedor ativo, demonstração não
    vencida e papel igual ao do token (mudar o papel invalida o token antigo). Senão, `401`.
  - Recurso de outro provedor responde `404` (nunca `403`), também ao ligar ids de outro provedor.
  - Login sem `tenantId` entra no último provedor usado; sem ele, no primeiro por nome. Usuário sem
    provedor ativo: `403`. `POST /auth/switch-tenant` troca de provedor (novo access + refresh; o
    refresh antigo é revogado). `GET /auth/me` devolve a pessoa, o provedor atual e os provedores dela.
  - O código de contrato do cliente é único **por provedor** (`uq_customer_tenant_contract`).
  - Os dados existentes antes da V11 foram para o provedor inicial "Provedor principal"
    (`7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001`); `ADMIN_EMAIL` vira dono da plataforma.
- **RT-17 Usuários do provedor e dono da plataforma**:
  - `/users` lista e altera só os vínculos do provedor atual. Cadastrar e-mail que já existe (em outro
    provedor) só cria o vínculo, sem mudar nome nem senha (`existingUser: true`); já membro → `409`;
    numa demonstração (SANDBOX) → `409`; num provedor STANDARD, conta que só está em demonstrações
    (RN-41) → `409` (`UserService.addMember`, vale também para `/platform/...`).
  - Desativar e mudar o papel valem só para o vínculo deste provedor; não valem para a própria conta
    (`409`). O acesso cai na hora porque o filtro e o refresh conferem o vínculo; os refresh tokens não
    são revogados (reapresentar um revogado derrubaria as sessões da pessoa nos outros provedores).
  - Redefinir a senha de quem também está em outro provedor: `409 "Este usuário também trabalha para
    outro provedor; só ele pode trocar a própria senha."`.
  - `/platform/tenants` (só `ROLE_PLATFORM`, conferido no banco a cada requisição): lista com contagem
    de membros e de elementos (OLTs + caixas + cabos + clientes), cria provedor com o primeiro
    administrador, resumo de um provedor, renomeia, ativa e desativa. `/platform/tenants/{id}/members`: a
    equipe de qualquer provedor com as regras de `/users` (`PlatformMemberController`; desativar = remover).
    `/platform/users`: todas as contas com os vínculos (duas consultas), bloquear/desbloquear a conta
    inteira (`app_user.active`, revoga as sessões; a própria → 409) e trocar a senha de qualquer conta. O dono da plataforma **não** lê a rede dos provedores
    (token sem `tid` não passa de `/auth/me` e `/platform/**`).
- **RT-18 Semeadura da demonstração** (`services/demo`): `DemoService.start` confere os limites, cria o
  provedor SANDBOX e o visitante (cada passo na própria transação, porque o RLS liga no começo da
  transação conforme o `TenantContext`) e então roda o `DemoNetworkSeeder` **pelos services de sempre**,
  sob `TenantContext`/`SecurityContext` do visitante: a rede nasce com as mesmas regras e validações da
  API, e o visitante é `ADMIN` do sandbox. Se a semeadura falha, o provedor e o
  visitante são apagados e o erro sobe (`500`). `DemoSessionLimiter` guarda as aberturas por endereço em
  memória (janela deslizante de 1 h, por instância): com várias instâncias o limite vale por instância.
  Atrás de proxy reverso, `server.forward-headers-strategy=native` para usar o IP do cliente (como no login).
  `AuthService.issueFor` emite os tokens e `AuthCookies` monta o cookie, iguais aos do login.
  A rota é pública, mas o filtro JWT ainda autentica um Bearer válido: o controller lê o usuário por
  `CurrentUserProvider.find()` (vazio sem token) e, se o provedor atual dele é `SANDBOX` e ele é membro,
  `DemoService` apaga esse sandbox depois de emitir a nova sessão (RN-42).
- **RT-19 Limpeza da demonstração** (`DemoCleanup`, `@Scheduled` a cada hora, primeira execução 5 min
  depois da subida; `config/SchedulingConfig`): apaga só provedores `SANDBOX` vencidos, um por transação
  (uma falha é registrada e não impede os outros). A rede, os vínculos e os refresh tokens saem por
  `ON DELETE CASCADE`; depois saem os usuários sem vínculo com nenhum outro provedor (dono da
  plataforma nunca). Sem migração: `tenant.kind` e `expires_at` já existiam (V11).
- **RT-20 Captura do histórico** (V16): a tabela `audit_change` é preenchida pela função/gatilho
  `audit_row()` (`AFTER INSERT OR UPDATE OR DELETE`, por linha) em 16 tabelas da rede. Não grava quando:
  não há `app.tenant_id` na transação; `app.audit_off = 'on'` (`services/audit/AuditSwitch`, usado na
  semeadura da demonstração, na limpeza e na exclusão do sandbox anterior em "Começar de novo" e em
  `adoptLegacyRows`); o `tenant_id` da linha difere de `app.tenant_id` (operações da plataforma em outro
  provedor); ou um UPDATE não muda nada. `app.user_id` é definido por `TenantAwareTransactionManager` a
  partir do usuário autenticado (nulo fora de requisição). O papel `geofiber_tenant` só tem `INSERT` e
  `SELECT` em `audit_change` (nunca altera nem apaga), com RLS como as demais tabelas.
- **RT-21 Relatório de ocupação** (`GET /reports/occupancy`, só leitura, qualquer papel do provedor):
  cada porta PON (ordem: nome da OLT, placa, porta) com `customers` = clientes não cancelados cujo
  caminho UPSTREAM passa por ela (o mesmo percurso do impacto, `ImpactService.customersPerOltPort`), e
  cada CTO que tem portas de atendimento (ordem: nome) com `ports`, `occupied` (com cliente ou marcada
  ocupada), `unavailable` (reservada ou com defeito, sem cliente) e `free` (o resto). OLT e CTO trazem
  `location` para o front filtrar pela área do mapa. Refaz o caminho de todos os clientes a cada pedido.
- **RT-22 Rede carregada de uma vez para o rastreio e o impacto:** cada pedido de rastreio, impacto ou
  ocupação lê a rede do provedor com uma consulta por tabela (`TraceNetworkLoader`: caixas, OLTs, portas
  PON, cabos, tubos, bandejas, fibras, pontas, conexões, fusões, splitters, portas de splitter, portas de
  atendimento, clientes e anexos de cabo) e anda nela na memória (`TraceNetwork`). O impacto usa uma
  carga só para o caminho de todos os clientes. O número de consultas não cresce com a rede
  (`TraceQueryCountIT`: no máximo 30 por pedido). Medição com `gradlew scaleTest` (`NetworkScaleIT`, 2 OLTs
  × 16 portas PON, cascata 1:8 + 1:8, 2.048 clientes), em 2026-12-08, na máquina de desenvolvimento:
  impacto de um cabo com 1.024 clientes de 48 s (17.897 consultas) para ~0,5 s (21); impacto de uma porta
  PON de 43 s para ~0,3 s; rastreio descendo de uma CEO de 0,9 s (351) para ~0,2 s (16); relatório de
  ocupação de 42 s para ~0,3 s (20).
- **RT-23 Rastreio por fibra cortada (RN-46):** o rastreio anda pelos pedaços como por fibras comuns; a
  ponta livre de um pedaço fica na caixa do corte (a ponta A em `startBox`, a B em `endBox`), então o
  pedaço do traçado e o comprimento vão só até o corte. Sem consulta a mais (as caixas já vêm na carga
  da RT-22).
- **RT-24 Rastreio pela ligação entre splitters (RN-47):** descendo, a saída ligada passa ao splitter de
  baixo (passo `SPLITTER`) e abre as saídas dele; subindo, a entrada alimentada sobe pela saída do
  splitter de cima. Começar no splitter de baixo (ou na entrada dele) e subir passa pelo de cima. "Sem
  sinal" (`NO_SIGNAL`) considera a ligação uma origem de sinal, como a fibra na entrada. Um ciclo vindo de
  dado torto termina com quebra `LOOP`. Impacto e relatórios usam o mesmo percurso. Sem consulta a mais.

---

## 5. Limitações conhecidas

- Histórico de alterações: a lista agrega todo o histórico do provedor antes de paginar (fica mais lenta
  conforme o histórico cresce); `q` tira acento só de uma lista fixa de letras latinas; não há carga
  inicial: elementos anteriores à V16 não têm entrada de criação, e a primeira entrada deles é a primeira
  alteração depois da atualização; a paginação por `OFFSET` pode repetir entradas se surgirem ações novas
  durante a rolagem (o cliente deve remover repetidas pelo `id`).

- A migração V5 converteu clientes ligados a splitters em portas de atendimento sem checar o
  tipo da caixa nem `powerCapacity`, numerando por ordem de UUID (sem impacto: não havia dados
  em produção).
- O erro do trigger de fonte única cai na mensagem 409 genérica.
- Listagens sem paginação e com consultas por item (N+1) em clientes, conexões e splitters.
- Rastreio, impacto e ocupação leem a rede inteira do provedor a cada pedido (RT-22): o tempo cresce com
  o total de linhas, inclusive fibras sem uso; cabos grandes (ex.: 144 fibras) pesam mesmo vazios.
- O corte da fibra (RN-46) ainda não tem perda própria; o cálculo de sinal fica para o orçamento óptico.
  A perda da ligação entre splitters (RN-47) é só guardada; o cálculo também fica para lá. A perda padrão
  das saídas (RN-48) usa valores de referência fixos; a configuração por provedor vem com o sinal esperado.
- O módulo da porta PON (RN-49) ainda não entra em nenhum cálculo: é o começo (potência) e o limite
  (sensibilidade) do sinal esperado, etapa seguinte do orçamento óptico.
- Numeração "maior + 1" e o trigger de fonte única não são protegidos contra requisições
  simultâneas (conflitos de numeração viram 409 pelas constraints).
- Portas de atendimento geradas por splitter não preenchem lacunas na numeração.
- Um usuário em vários provedores tem uma só senha; só ele a troca (`PUT /auth/password`, RN-45). Ainda
  não há "esqueci a senha".
