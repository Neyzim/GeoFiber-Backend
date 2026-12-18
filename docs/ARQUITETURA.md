# GeoFiber Backend — Arquitetura

Como o código está organizado e por quê. O que o sistema garante (RN/RT) está em
[`SPECS.md`](SPECS.md); o contrato para quem consome a API, em [`API.md`](API.md).

Stack: Java 17, Spring Boot 4.1 / Hibernate 7, PostgreSQL + PostGIS, Flyway, Lombok, springdoc-openapi,
Gradle, Testcontainers.

## Camadas

Pacote base `com.geofiber.geofiber_backend`, organizado **por camada e depois por tipo de elemento** (`entities/cable`, `services/cable`, `controllers/cable`, ...). Camadas: `controllers` → `services` → `repositories`, com `dto` (records de request/response) e `entities` (JPA). Controllers nunca expõem entidades.

### Banco e schema

- Schema é **só via Flyway** (`src/main/resources/db/migration`, V1..Vn); `ddl-auto=validate`. Toda mudança de entidade exige nova migration — nunca edite uma migration existente.
- Geometrias PostGIS em SRID 4326 (JTS). Conversão DTO↔geometria fica em `services/geo/GeometryMapper`; coordenadas nos DTOs são objetos `CoordinateDto {longitude, latitude}` (x = longitude).
- Parte das invariantes também é garantida no banco (checks, triggers), além dos services.
- `open-in-view=false`: carregue o que precisar dentro do `@Transactional` do service.

### Modelo de domínio (o que exige ler vários arquivos)

- **Cabos** se ligam a caixas/OLTs por uma lista ordenada de `CableAttachment` (START, PASS_THROUGH*, END). Cabo → tubos loose → fibras.
- **Fibras têm duas pontas, A e B** (A = lado da OLT). `fiber_termination` é a **única fonte da verdade** de qual ponta está ligada a qual porta (OLT, splitter, porta de atendimento). Toda ligação/troca passa por `services/termination/FiberTerminationService` (`relink`). Pontas padrão: porta OLT←A; entrada do splitter←B; saída do splitter←A; porta de atendimento←B; emenda: entrada B / saída A.
- **Sangria** (`services/cable/FiberCutService`, RN-46): fibra cortada numa caixa de passagem vira dois `FiberEntity` (mesmo cabo, tubo, número e cor) com `startBox`/`endBox` (nulo = ponta do cabo); assim continua valendo "fibra + ponta A/B" em todo lugar. A faixa de um pedaço na lista do cabo vem de `FiberCutService.pieceRange`. O rastreio põe a ponta livre na caixa do corte (`TraceNetwork.cableEndLocation`).
- **Splitter ligado em splitter** (`SplitterService.feed`/`unfeed`, RN-47): a ligação fica na **entrada** do splitter de baixo (`SplitterPortEntity.fedBy` → a saída de cima, e `feedAttenuationDb`); a resposta mostra `linkedPortId` dos dois lados (`SplitterPortRepository.findAllByFedBy_IdIn`). O rastreio anda por ela com `TraceNetwork.fedInputOf`/`feederOf` e `hasSignalSource` (RT-24).
- **Porcentagem das saídas** (RN-48): `SplitterPortEntity.sharePercent`, só nas saídas do desbalanceado. `services/splitter/SplitterShares` confere o pedido (`validate`) e calcula a perda padrão de uma saída (`defaultLossDb`: tabela do balanceado ou `10·log10(100/%) + 0,5`), devolvida em `SplitterPortResponse.defaultAttenuationDb` sem ser gravada.
- **Módulo da porta PON** (RN-49): `PonModuleEntity` (tabela `pon_module`, por provedor, com RLS) e `OltPortEntity.ponModule`. `PonModuleService.list` semeia as classes genéricas uma vez (trava o provedor com `TenantRepository.findByIdForUpdate` e marca `pon_modules_seeded`); a troca do módulo da porta fica em `OltPortService.setModule`/`setModuleInBulk`, separada do `PUT` da porta para quem liga fibra não apagar o módulo.
- **Conexões ópticas** (`OpticalConnection`) unem duas terminações: fusão (emenda numa bandeja) ou conector.
- **Porta de atendimento** (CTO) tem uma única fonte óptica: uma saída de splitter **ou** uma fibra. Cliente se liga à porta de atendimento.
- **Status de porta** é calculado por `services/common/PortStatusResolver`: FAULTY prevalece sobre OCCUPIED.
- **Vários provedores** (SPECS RT-16/17): tabelas de rede estendem `entities/tenant/TenantOwnedEntity`
  (`@TenantId`); o filtro JWT põe o provedor em `security/TenantContext`; `config/TenantAwareTransactionManager`
  liga o Row Level Security (V12, papel `geofiber_tenant`) em cada transação. Entidade nova de rede: estender
  `TenantOwnedEntity` e, na migração, `tenant_id` + política `tenant_isolation` (ver V11/V12). Trabalho
  fora de requisição (runner, job) usa `TenantContext.runAs(...)`. Recurso de outro provedor é `404`.
- **Papéis** (SPECS RN-43, RT-15): `ADMIN`, `MEMBER` e `VIEWER` por provedor. A rede é do provedor (não há dono
  por criador; `created_by` é só histórico). Quem pode escrever é decidido só no `SecurityConfig` pelo método
  HTTP (`GET` para os três, escrita para `ADMIN`/`MEMBER`): endpoint novo de leitura precisa ser `GET`.
- **Demonstração** (SPECS RN-38..40, RT-18/19; `DEMO_ENABLED`, padrão `false`): `services/demo` (`DemoService`,
  `DemoNetworkSeeder`, `DemoSessionLimiter`, `DemoCleanup`, `DemoSettings`) e `controllers/demo/DemoController`
  (`GET /demo`, `POST /demo/sessions`). O seeder usa os services como o visitante (sob `TenantContext`);
  o limite por IP é em memória. O `IntegrationTest` liga `geofiber.demo.enabled=true` e zera o limitador.
- **Histórico de alterações** (SPECS RN-44, RT-20; V16): a tabela `audit_change` (`tenant_id`, `tx_id`,
  `changed_at`, `user_id` sem FK, `table_name`, `row_id`, `scope_ids uuid[]` com o id da linha e dos pais até
  o cabo/caixa, `action`, `old_row`/`new_row` em jsonb) é escrita só pelo gatilho `audit_row()` em 16 tabelas;
  o código Java não grava nada. Os interruptores vêm de variáveis da transação: `app.tenant_id`,
  `app.user_id` (`TenantAwareTransactionManager`) e `app.audit_off` (`services/audit/AuditSwitch`, obrigatório
  dentro de transação). Leitura em `controllers/audit`, `services/audit` (`AuditService`, `AuditKinds` com a
  tabela, o nível, o pai, o rótulo e os nomes de campo da API de cada tipo), `dto/audit` e `enums/audit`.
  Tabela nova de rede que deva aparecer no histórico: acrescentar o gatilho na migração e o tipo em `AuditKinds`.
- **Rastreio e impacto** (SPECS RT-22): `services/trace/TraceNetworkLoader` lê a rede do provedor com uma
  consulta por tabela e monta `TraceNetwork` (índices na memória, um por pedido, válido só dentro da
  transação); `TraceWalk` anda nela sem consultar o banco. O impacto (`ImpactService`) e a ocupação
  (`ReportService`) pedem o caminho de todos os clientes de uma vez (`TraceService.upstreamOf(List)`).
  Consulta nova dentro da travessia: acrescentar a tabela ao loader e o índice ao `TraceNetwork`, nunca
  chamar repositório no meio da caminhada (o `TraceQueryCountIT` pega).
- **Cliente** tem status ACTIVE/BLOCKED/CANCELLED; cancelar libera a porta (exceto se FAULTY). Mudanças de status/porta são gravadas em `customer_status_history`; DELETE é só para cadastro feito por engano.
- `readmodel/` contém leituras agregadas para o frontend (cabos de uma caixa/OLT, fibras com ligação de cada ponta, visão geral da caixa) e `POST /cables/{id}/structure` (cria tubos + fibras em uma transação, cores ABNT).

### Erros e API

- Erros de negócio são lançados com `services/common/ServiceErrors` (`notFound(...)`, `conflict(...)`) e viram `ProblemDetail` (RFC 7807) em `controllers/errors/ApiExceptionHandler`: 400 validação, 404, 409 regra de negócio, 500 inesperado.
- Endpoints sob `/api/v1`. CORS em `config/CorsConfig`; OpenAPI em `config/OpenApiConfig` (adiciona respostas 400/404/409 padrão). Novos endpoints levam `@Tag`/`@Operation` e os DTOs de request, `@Schema`.

## Testes

- Testes de integração (`*IT`) estendem `support/IntegrationTest`: PostGIS real (`postgis/postgis:18-3.7`) via Testcontainers, MockMvc, e **TRUNCATE de todas as tabelas após cada teste**.
- `IntegrationTest` já cria o provedor de teste (`tenantId`) e um admin; `newTenant`, `newUser`,
  `addMembership`, `tokenFor` e `fixturesFor` montam outro provedor. Isolamento em `tenant/*IT`.
- `support/NetworkFixtures` monta a rede pela própria API (caixas, cabos, fibras, splitters...) — reutilize-o em vez de inserir dados direto.
- Testes unitários puros ficam em `services/...` (ex.: `PortStatusResolverTest`).
- `support/ProviderNetwork` monta uma rede em cascata (OLT → CEO com 1:N → CTOs com 1:N → clientes) do
  tamanho que se pedir. `trace/TraceQueryCountIT` limita as consultas do rastreio e do impacto;
  `scale/NetworkScaleIT` (tag `escala`, fora do `test`) mede tempo e consultas numa rede de provedor real:
  `gradlew scaleTest` (cerca de 3 minutos; resultado nas linhas `ESCALA` em
  `build/test-results/scaleTest`).

## Decisões de modelagem

- Nome, descrição, UUID e status de uso comuns ficam em `NetworkAssetEntity` (superclasse sem tabela).
- A ligação de uma fibra com qualquer porta é guardada na ponta da fibra (`fiber_termination`),
  que é a única fonte da verdade. Assim a mesma ligação nunca fica registrada em dois lugares.
- Fusões e conexões por conector são `optical_connection` (tipo `FUSION` ou `CONNECTOR`) dentro
  de uma caixa. A emenda acrescenta a bandeja e a posição.
- Status e enums são gravados como texto, para os dados ficarem legíveis no PostgreSQL.
- O schema evolui só por novas migrações Flyway. Migrações já aplicadas nunca são editadas.
