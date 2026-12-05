# Vários provedores (núcleo multi-tenant) — plano do backend

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Cada dado de rede pertence a um provedor; usuário pode estar em vários provedores e trocar;
isolamento garantido por token, Hibernate `@TenantId` e Row Level Security, provado por testes.

**Architecture:** Tabelas compartilhadas com `tenant_id`. O filtro JWT põe o provedor do token num
`TenantContext`; o Hibernate filtra e preenche `tenant_id` pelo `@TenantId`; um
`JpaTransactionManager` próprio roda `set_config('app.tenant_id', …, true)` e
`SET LOCAL ROLE geofiber_tenant` no início de cada transação, e políticas RLS no PostgreSQL escondem
o resto. Vínculo usuário × provedor em `tenant_membership`.

**Tech Stack:** Java 17, Spring Boot 4.1.2, Hibernate 7, PostgreSQL + PostGIS, Flyway, JJWT,
Testcontainers, MockMvc.

**Spec:** `C:\Users\Admin\Documents\GeoFiber\docs\superpowers\specs\2026-11-24-varios-provedores-design.md`
(no repositório do frontend). A demonstração ("Experimentar") e o frontend têm planos próprios.

## Global Constraints

- Schema só por Flyway, migração nova a cada mudança (V9…); `ddl-auto=validate`.
- Provedor vem **só do token** (`tid`), nunca de corpo, cabeçalho ou parâmetro.
- Item de outro provedor responde **404**, nunca 403.
- Sem provedor no contexto, nada de rede é lido nem gravado (falha fechada).
- `set_config(..., true)` e `SET LOCAL`: valem só na transação (Session pooler do Supabase reaproveita conexões).
- Erros em ProblemDetail via `ServiceErrors`; textos em pt-BR.
- Código em inglês; docs e commits em português. Nunca commitar sem o dono pedir (os passos "Commit" são sugestões de mensagem para o dono).
- Tabelas de rede (16): `network_box`, `network_cable`, `network_olt`, `olt_port`, `loose_tube`, `fiber`, `cable_attachment`, `tray`, `splitter`, `splitter_port`, `service_port`, `fiber_termination`, `optical_connection`, `splice`, `customer`, `customer_status_history`.
- Provedor inicial da migração: nome `Provedor principal`.
- Mensagens fixas: sem vínculo → `Seu usuário não está em nenhum provedor ativo.`; senha de usuário de outro provedor → `Este usuário também trabalha para outro provedor; só ele pode trocar a própria senha.`

## Review Focus

1. Consulta nativa (`nativeQuery = true`, `JdbcTemplate`) sem filtro de provedor → RLS tem de devolver só o provedor do token (Task 4, `RowLevelSecurityIT`).
2. Conexão do pool reaproveitada depois de uma requisição do provedor A → a próxima transação sem provedor não vê nada de A (Task 4, `previousTenantDoesNotLeakIntoNextTransaction`).
3. Ligar algo do provedor B a um id do provedor A (fusão, anexo de cabo, porta de atendimento, cliente) → 404 e nada gravado (Task 5).
4. Vínculo desativado com access token ainda válido → 401 na requisição seguinte (Task 1).
5. Tabela de rede nova criada no futuro sem `tenant_id`/política → teste-guarda falha (Task 4, `everyNetworkTableHasTenantPolicy`).

---

### Task 1: Provedor, vínculo e provedor no token

**Files:**
- Create: `src/main/resources/db/migration/V9__tenants.sql`
- Create: `entities/tenant/TenantEntity.java`, `entities/tenant/TenantMembershipEntity.java`, `enums/tenant/TenantKindEnum.java`
- Create: `repositories/tenant/TenantRepository.java`, `repositories/tenant/TenantMembershipRepository.java`
- Create: `security/TenantContext.java`
- Modify: `entities/user/AppUserEntity.java`, `entities/user/RefreshTokenEntity.java`, `security/AuthenticatedUser.java`, `security/JwtService.java`, `security/JwtAuthenticationFilter.java`, `security/SecurityConfig.java`
- Modify: `test/.../support/IntegrationTest.java` e os testes que chamam `jwtService.issue` (`CreatorStampIT`, `JwtFilterIT`, `JwtServiceTest`, `OwnershipWriteIT`, `UserAdminIT`)
- Test: `test/.../tenant/TenantTokenIT.java`, `JwtServiceTest`

**Interfaces:**
- Produces:
  - `TenantKindEnum { STANDARD, SANDBOX }`
  - `TenantEntity`: `UUID id, String name, TenantKindEnum kind, boolean active, Instant createdAt, Instant expiresAt` (tabela `tenant`)
  - `TenantMembershipEntity`: `UUID id, AppUserEntity user, TenantEntity tenant, UserRoleEnum role, boolean active, Instant createdAt` (tabela `tenant_membership`, único `user_id, tenant_id`)
  - `TenantMembershipRepository.findActive(UUID userId, UUID tenantId): Optional<TenantMembershipEntity>` — vínculo ativo **e** provedor ativo **e** (`expires_at` nulo ou futuro)
  - `AppUserEntity`: + `boolean platformAdmin`, + `UUID lastTenantId` (`role` continua até a Task 2)
  - `RefreshTokenEntity`: + `UUID tenantId` (nulo só para dono da plataforma sem vínculo)
  - `AuthenticatedUser(UUID id, UUID tenantId, UserRoleEnum role, boolean platformAdmin)` — `tenantId`/`role` nulos no token de plataforma
  - `JwtService.issue(UUID userId, UUID tenantId, UserRoleEnum role, boolean platformAdmin): String` — claims `sub`, `tid`, `role`, `pa`
  - `TenantContext.set(UUID)`, `TenantContext.current(): Optional<UUID>`, `TenantContext.clear()`, `TenantContext.runAs(UUID, Runnable)` / `callAs(UUID, Supplier<T>)` (restaura o anterior)
  - Autoridades do Spring: `ROLE_ADMIN`/`ROLE_MEMBER` do papel no provedor; `ROLE_PLATFORM` se `pa`
  - `IntegrationTest`: `protected UUID tenantId` (provedor do teste), `protected UUID newTenant(String name)`, `protected UUID newUser(String email, UUID tenantId, UserRoleEnum role)`, `protected String tokenFor(UUID userId, UUID tenantId, UserRoleEnum role)`

- [ ] **Step 1: Escrever os testes que falham**

`JwtServiceTest`: `issuedTokenCarriesTenantRoleAndPlatformFlag` — `verify(issue(u, t, MEMBER, true))` devolve `AuthenticatedUser(u, t, MEMBER, true)`; `platformTokenHasNoTenant` — `issue(u, null, null, true)` → `tenantId()` e `role()` nulos.

`TenantTokenIT` (estende `IntegrationTest`):
- `activeMembershipAuthenticates`: `GET /api/v1/olts` com `tokenFor(user, tenantId, MEMBER)` → 200.
- `deactivatedMembershipIsRejectedImmediately`: desativa o vínculo por `jdbc.update("UPDATE tenant_membership SET active = false WHERE user_id = ?", user)`; o mesmo token → 401.
- `deactivatedTenantIsRejected`: `UPDATE tenant SET active = false` → 401.
- `expiredSandboxIsRejected`: provedor `SANDBOX` com `expires_at` no passado → 401.
- `tokenForTenantWithoutMembershipIsRejected`: `tokenFor(user, outroTenant, ADMIN)` sem vínculo nesse provedor → 401.
- `platformTokenCannotReachNetwork`: `jwtService.issue(user, null, null, true)` → `GET /api/v1/olts` → 403.

- [ ] **Step 2: Rodar e ver falhar**

Run: `./gradlew test --tests "*JwtServiceTest" --tests "*TenantTokenIT"`
Expected: FAIL (compilação: `issue` com 4 argumentos não existe).

- [ ] **Step 3: Migração `V9__tenants.sql`**

Cria `tenant` (`kind` com CHECK `STANDARD|SANDBOX`, `active` padrão true, `created_at` padrão now()),
`tenant_membership` (FKs `ON DELETE CASCADE` para `app_user` e `tenant`, `role` CHECK `ADMIN|MEMBER`,
único `user_id, tenant_id`, índice em `tenant_id`), `app_user.platform_admin boolean not null default false`,
`app_user.last_tenant_id uuid references tenant(id) on delete set null`,
`refresh_token.tenant_id uuid references tenant(id) on delete cascade`.
Cria **um** provedor `Provedor principal` (`STANDARD`) e um vínculo para cada usuário existente com o
`role` atual dele; preenche `refresh_token.tenant_id` com esse provedor.

- [ ] **Step 4: Entidades, repositórios, `TenantContext`, `JwtService`, filtro**

O filtro, depois de `jwtService.verify`: se o token tem `tid`, chama
`memberships.findActive(user.id(), user.tenantId())`; sem resultado, não autentica (cadeia → 401).
Com sucesso, `TenantContext.set(tid)` e, no `finally` do filtro, `TenantContext.clear()`.
O filtro passa a receber `TenantMembershipRepository` (construtor; `SecurityConfig` injeta).
Token sem `tid` e sem `pa` → não autentica.
`SecurityConfig`: `/api/v1/platform/**` exige `ROLE_PLATFORM`; o resto (fora os públicos) exige
`ROLE_ADMIN` ou `ROLE_MEMBER` — token só de plataforma recebe 403 na rede.
`AuthService.issue(user)` passa a usar o vínculo do provedor inicial (`firstActiveMembership` por nome
do provedor) — só para manter o login funcionando; a Task 2 refaz o login.

- [ ] **Step 5: `IntegrationTest` e testes existentes**

`createFixtures`: cria o provedor `Provedor de teste`, o admin de teste com vínculo `ADMIN` nele, e
`token = tokenFor(adminId, tenantId, ADMIN)`. Atualiza as chamadas de `jwtService.issue` nos testes
listados para `tokenFor(..., tenantId, ...)` (cada usuário criado ali ganha vínculo no `tenantId`).
`UserService.create` ainda grava `role` (até a Task 2).

- [ ] **Step 6: Rodar a suíte inteira**

Run: `./gradlew test`
Expected: PASS (todos, inclusive `TenantTokenIT` e `JwtServiceTest`).

- [ ] **Step 7: Docs + commit sugerido**

`docs/SPECS.md`: RN de provedor e vínculo; `API.md`: claims do token. Mensagem:
`feat: tenants, memberships and tenant claim in the access token`

---

### Task 2: Login com provedor, troca, refresh e `/auth/me`

**Files:**
- Create: `src/main/resources/db/migration/V10__drop_user_role.sql`
- Create: `dto/auth/SwitchTenantRequest.java`, `dto/auth/MeResponse.java`, `dto/auth/TenantSummary.java`
- Modify: `dto/auth/LoginRequest.java`, `services/auth/AuthService.java`, `services/auth/AuthTokens.java`, `controllers/auth/AuthController.java`, `entities/user/AppUserEntity.java`, `repositories/user/AppUserRepository.java`, `services/auth/UserService.java` (`create` sem `role`; `firstAdmin` sai), `services/auth/BootstrapAdminRunner.java`
- Test: `test/.../auth/AuthIT.java`, `test/.../auth/TenantSwitchIT.java`

**Interfaces:**
- Consumes: Task 1 (`TenantMembershipRepository`, `JwtService.issue` 4 args, `RefreshTokenEntity.tenantId`).
- Produces:
  - `LoginRequest(String email, String password, UUID tenantId)` — `tenantId` opcional
  - `SwitchTenantRequest(@NotNull UUID tenantId)`
  - `TenantSummary(UUID id, String name, TenantKindEnum kind, UserRoleEnum role, Instant expiresAt)`
  - `MeResponse(UUID id, String name, String email, boolean platformAdmin, TenantSummary tenant, List<TenantSummary> tenants)` — `tenant` nulo no token de plataforma; `tenants` = vínculos ativos de provedores ativos, por nome
  - `AuthService.login(String email, String password, UUID tenantId): AuthTokens`
  - `AuthService.switchTenant(UUID userId, String rawRefreshToken, UUID tenantId): AuthTokens`
  - `AuthService.me(AuthenticatedUser user): MeResponse`
  - `POST /api/v1/auth/switch-tenant` (autenticado, cookie de refresh), `GET /api/v1/auth/me` (autenticado, também com token de plataforma)
  - `UserService.create(String name, String email, String rawPassword): AppUserEntity` (sem papel)

- [ ] **Step 1: Testes que falham**

`AuthIT` (ajustar os existentes à nova assinatura) e novos:
- `loginWithoutTenantUsesLastUsedTenant`: usuário com vínculos em A e B, `last_tenant_id = B` → token com `tid = B`.
- `loginWithoutLastTenantPicksFirstByName`: vínculos em "Beta" e "Alfa" → `tid` de "Alfa".
- `loginWithExplicitTenantWithoutMembershipIs401`.
- `loginWithoutAnyActiveMembershipIs403WithMessage`: `detail` = `Seu usuário não está em nenhum provedor ativo.`
- `platformAdminWithoutMembershipGetsPlatformToken`: `GET /auth/me` → `platformAdmin: true`, `tenant: null`.
- `refreshKeepsTenantAndRechecksMembership`: após desativar o vínculo, `/auth/refresh` → 401.

`TenantSwitchIT`:
- `switchIssuesTokenForOtherTenantAndRevokesOldRefresh`: troca A→B; novo token `tid = B`; o cookie antigo em `/auth/refresh` → 401; `last_tenant_id = B`.
- `switchToTenantWithoutMembershipIs404`.
- `meListsActiveTenantsWithRoles`: A (ADMIN), B (MEMBER), C desativado → `tenants` = [A, B] com papéis; `tenant.id` = do token.

- [ ] **Step 2: Rodar e ver falhar** — `./gradlew test --tests "*AuthIT" --tests "*TenantSwitchIT"` → FAIL.

- [ ] **Step 3: `V10__drop_user_role.sql`** remove `app_user.role`; tirar `role` de `AppUserEntity`, `UserResponse` passa a levar o papel do vínculo (Task 6 termina).

- [ ] **Step 4: Implementar login/troca/me**

Escolha do provedor no login: `tenantId` informado → exige `findActive`, senão 401; sem `tenantId` →
`last_tenant_id` com vínculo ativo, senão primeiro vínculo ativo por `tenant.name`; nenhum e
`platformAdmin` → token sem `tid`; nenhum e não plataforma → 403. Grava `last_tenant_id` no login e
na troca. Refresh: confere `findActive(user, token.tenantId)` (ou `platformAdmin` se `tenantId` nulo).
`BootstrapAdminRunner`: cria o admin inicial se não há usuário, marca `platformAdmin = true` no usuário de
`ADMIN_EMAIL` (sempre, idempotente) e cria vínculo `ADMIN` dele no `Provedor principal` se o provedor
existir e não houver vínculo. `adoptLegacyRows` roda dentro de `TenantContext.runAs(provedor principal)`.

- [ ] **Step 5: Suíte inteira** — `./gradlew test` → PASS.

- [ ] **Step 6: Docs + commit sugerido** — `API.md` (login, troca, me), `docs/SPECS.md`.
`feat: tenant-aware login, tenant switch and /auth/me`

---

### Task 3: `tenant_id` nas tabelas de rede + Hibernate `@TenantId`

**Files:**
- Create: `src/main/resources/db/migration/V11__network_tenant_column.sql`
- Create: `entities/tenant/TenantOwnedEntity.java` (`@MappedSuperclass`)
- Create: `config/TenantIdentifierResolver.java`, `config/HibernateTenancyConfig.java`
- Modify: `entities/network/NetworkAssetEntity.java` e as 13 entidades de rede que não herdam dele (passam a herdar `TenantOwnedEntity`)
- Test: `test/.../tenant/TenantIsolationIT.java` (primeira parte)

**Interfaces:**
- Consumes: `TenantContext` (Task 1).
- Produces:
  - `TenantOwnedEntity`: campo `@TenantId @Column(name = "tenant_id", nullable = false, updatable = false) UUID tenantId`
  - `TenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID>`: devolve `TenantContext.current()` ou `TenantIdentifierResolver.NONE` (`00000000-0000-0000-0000-000000000000`); `validateExistingCurrentSessions()` = true
  - `HibernateTenancyConfig`: `HibernatePropertiesCustomizer` registrando o resolver em `AvailableSettings.MULTI_TENANT_IDENTIFIER_RESOLVER`
  - `IntegrationTest`: `protected NetworkFixtures fixturesFor(UUID userId, UUID tenantId)` (fixtures com token de outro provedor)

- [ ] **Step 1: Testes que falham** — `TenantIsolationIT`, com rede montada em A (`fx`) e usuário de B:
- `listsDoNotShowOtherTenant`: `GET /olts`, `/boxes`, `/cables`, `/customers` de B → listas vazias.
- `getByIdOfOtherTenantIs404`: OLT, caixa, cabo, cliente de A → 404.
- `createdRowsGetTenantFromToken`: B cria uma OLT; `SELECT tenant_id FROM network_olt WHERE id = ?` = B.
- `sameContractCodeAllowedInDifferentTenants`: A e B criam cliente `CT-1` → 201 nos dois; repetido em A → 409.

- [ ] **Step 2: Rodar e ver falhar** — `./gradlew test --tests "*TenantIsolationIT"` → FAIL.

- [ ] **Step 3: `V11`** — nas 16 tabelas: `ADD COLUMN tenant_id uuid`; preencher com o provedor
`Provedor principal`; `SET NOT NULL`; `SET DEFAULT current_setting('app.tenant_id', true)::uuid`;
FK `tenant(id) ON DELETE CASCADE`; índice `ix_<tabela>_tenant`. Trocar o único de
`customer.contract_code` por (`tenant_id`, `contract_code`) (nome `uq_customer_tenant_contract`;
ajustar a mensagem em `controllers/errors/ConstraintMessages` se ela usa o nome antigo).

- [ ] **Step 4: Entidades e resolver.** Toda escrita de rede já roda com provedor (vem do filtro);
o `BootstrapAdminRunner` já usa `runAs` (Task 2).

- [ ] **Step 5: Suíte inteira** — `./gradlew test` → PASS.

- [ ] **Step 6: Docs + commit sugerido** — `docs/SPECS.md` (RT de isolamento, contrato único por provedor).
`feat: tenant_id on network tables with Hibernate @TenantId`

---

### Task 4: Row Level Security e gancho na transação

**Files:**
- Create: `src/main/resources/db/migration/V12__row_level_security.sql`
- Create: `config/TenantAwareTransactionManager.java` (+ bean em `HibernateTenancyConfig`)
- Test: `test/.../tenant/RowLevelSecurityIT.java`, `test/.../tenant/TenancyGuardIT.java`

**Interfaces:**
- Consumes: `TenantContext`, `TenantOwnedEntity`.
- Produces: `TenantAwareTransactionManager extends JpaTransactionManager` — em `doBegin`, depois do `super`, se `TenantContext.current()` existe, na conexão da transação: `select set_config('app.tenant_id', ?, true)` e `SET LOCAL ROLE geofiber_tenant`. Bean `transactionManager` (substitui o automático).

- [ ] **Step 1: Testes que falham**

`RowLevelSecurityIT` (usa `TransactionTemplate` + `JdbcTemplate`, rede de A montada por `fx`):
- `nativeSelectSeesOnlyCurrentTenant`: em `TenantContext.runAs(B, …)` dentro de transação, `SELECT count(*) FROM network_olt` = 0; com A = 1.
- `noTenantSeesNothing`: transação com `SET LOCAL ROLE geofiber_tenant` e sem provedor → 0 linhas.
- `insertWithOtherTenantIdIsRejected`: em B, `INSERT INTO network_olt (..., tenant_id) VALUES (..., A)` → `DataAccessException` (WITH CHECK).
- `previousTenantDoesNotLeakIntoNextTransaction`: transação em A, depois transação sem provedor mas com `SET LOCAL ROLE geofiber_tenant` → `current_setting('app.tenant_id', true)` vazio/nulo e 0 linhas.
- `nativeRepositoryQueryIsFiltered`: chamada de uma consulta nativa existente de `SpliceRepository` em B para dados de A → vazia.

`TenancyGuardIT`:
- `everyNetworkTableHasTenantPolicy`: para toda tabela de `public` exceto `flyway_schema_history`, `spatial_ref_sys`, `app_user`, `refresh_token`, `tenant`, `tenant_membership`: tem coluna `tenant_id`, `relrowsecurity` e `relforcerowsecurity` verdadeiros e uma política em `pg_policies`.
- `everyEntityOfNetworkTableIsTenantOwned`: pelo metamodelo JPA, toda entidade mapeada numa tabela com `tenant_id` herda `TenantOwnedEntity`.

- [ ] **Step 2: Rodar e ver falhar** — `./gradlew test --tests "*RowLevelSecurityIT" --tests "*TenancyGuardIT"` → FAIL.

- [ ] **Step 3: `V12`**

```sql
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'geofiber_tenant') THEN
    CREATE ROLE geofiber_tenant NOLOGIN NOBYPASSRLS;
  END IF;
END $$;
GRANT geofiber_tenant TO CURRENT_USER;
GRANT USAGE ON SCHEMA public TO geofiber_tenant;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO geofiber_tenant;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO geofiber_tenant;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO geofiber_tenant;
-- para cada uma das 16 tabelas de rede:
ALTER TABLE <t> ENABLE ROW LEVEL SECURITY;
ALTER TABLE <t> FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON <t>
  USING (tenant_id = current_setting('app.tenant_id', true)::uuid)
  WITH CHECK (tenant_id = current_setting('app.tenant_id', true)::uuid);
```

Conferir que funções/triggers das migrações antigas funcionam com o papel `geofiber_tenant` (a suíte inteira prova).

- [ ] **Step 4: `TenantAwareTransactionManager`.** Pegar o `EntityManagerHolder` do `TransactionSynchronizationManager` e usar `session.doWork(connection -> …)` com `PreparedStatement` para o `set_config`.

- [ ] **Step 5: Suíte inteira** — `./gradlew test` → PASS. Procurar no log por `permission denied` (privilégio faltando no papel).

- [ ] **Step 6: Docs + commit sugerido** — `docs/PUBLICAR.md` e `docs/PUBLICAR-GRATUITO.md` (papel `geofiber_tenant` criado pela migração; o usuário do banco precisa de `CREATEROLE` na primeira subida), `docs/SPECS.md` (RT de RLS).
`feat: row level security per tenant with transaction-scoped tenant`

---

### Task 5: Isolamento em todos os recursos

**Files:**
- Modify: `test/.../tenant/TenantIsolationIT.java`
- Modify (só se um teste falhar): services que usam um id recebido sem buscar a entidade antes

**Interfaces:**
- Consumes: `fixturesFor` (Task 3), `NetworkFixtures`.

- [ ] **Step 1: Testes** (rede completa em A com OLT+porta, caixa CTO+bandeja+splitter+porta de atendimento, cabo+tubo+fibras+anexos, fusão, conexão, cliente com histórico; usuário de B):
- `everyGetOfOtherTenantIs404` — parametrizado por URL: `/olts/{id}`, `/olts/{id}/ports`, `/boxes/{id}`, `/boxes/{id}/overview`, `/boxes/{id}/trays`, `/cables/{id}`, `/cables/{id}/fibers`, `/cables/{id}/attachments`, `/splitters/{id}`, `/service-ports/{id}`, `/splices/{id}`, `/connections/{id}`, `/customers/{id}`, `/customers/{id}/history`, `/trace/fibers/{id}` (e os outros `kind` de `TraceKindEnum`), `/impact/cables|boxes|olts/{id}` (usar as rotas reais dos controllers; conferir cada uma).
- `everyWriteOfOtherTenantIs404` — `PUT`/`PATCH`/`DELETE` dos mesmos recursos → 404 e a linha de A intacta.
- `linkingToOtherTenantIdIs404` — B cria caixa própria e tenta: anexar o cabo de A, fundir fibras de A, ligar a porta de atendimento à saída de splitter de A, cliente na porta de atendimento de A → 404 e nada gravado em A.
- `importDoesNotMatchOtherTenant` — importar em B um elemento com o mesmo nome e posição de um de A → tratado como novo.
- `networkReadReturnsOnlyOwnTenant` — leituras agregadas do mapa (`NetworkReadController`) de B não trazem A.

- [ ] **Step 2: Rodar** — `./gradlew test --tests "*TenantIsolationIT"`. Para cada falha, corrigir o service para buscar o id (sob o provedor) antes de usar.

- [ ] **Step 3: Suíte inteira** — `./gradlew test` → PASS.

- [ ] **Step 4: Commit sugerido** — `test: tenant isolation across every resource`

---

### Task 6: Usuários do provedor

**Files:**
- Create: `dto/user/SetRoleRequest.java`, `dto/user/CreateUserResponse.java`
- Modify: `services/auth/UserService.java`, `controllers/user/UserController.java`, `dto/user/UserResponse.java`, `dto/user/CreateUserRequest.java`
- Test: `test/.../user/UserAdminIT.java`

**Interfaces:**
- Produces:
  - `UserResponse(UUID id, String name, String email, UserRoleEnum role, boolean active)` — `role`/`active` do **vínculo** no provedor atual
  - `CreateUserResponse(UserResponse user, boolean existingUser)`
  - `UserService.listMembers(UUID tenantId)`, `addMember(UUID tenantId, String name, String email, String rawPassword, UserRoleEnum role): CreateUserResponse`, `setMemberActive(UUID actorId, UUID tenantId, UUID userId, boolean active)`, `setMemberRole(UUID actorId, UUID tenantId, UUID userId, UserRoleEnum role)`, `resetPassword(UUID tenantId, UUID userId, String rawPassword)`
  - `PATCH /api/v1/users/{id}/role` `{role}`

- [ ] **Step 1: Testes que falham** (`UserAdminIT`):
- `listsOnlyMembersOfCurrentTenant`.
- `creatingExistingEmailAddsMembershipKeepingPassword`: usuário de B cadastrado em A → 201, `existingUser: true`; login com a senha antiga funciona.
- `creatingExistingEmailInSandboxIs409`.
- `deactivateChangesOnlyThisTenantMembership`: o usuário continua entrando em B.
- `deactivateRevokesRefreshTokensOfThisTenantOnly`.
- `cannotDeactivateOrDemoteSelf` → 409.
- `resetPasswordOfUserInOtherTenantIs409WithMessage`.
- `adminOfOtherTenantGets404ForMember`.
- `setRoleChangesMembershipRole`.

- [ ] **Step 2: Ver falhar** — `./gradlew test --tests "*UserAdminIT"` → FAIL.

- [ ] **Step 3: Implementar.** O provedor vem de `currentUser.current().tenantId()`. `RefreshTokenRepository.revokeAllByUserIdAndTenantId(UUID, UUID, Instant)` novo.

- [ ] **Step 4: Suíte inteira** — `./gradlew test` → PASS.

- [ ] **Step 5: Docs + commit sugerido** — `API.md` (usuários do provedor). `feat: tenant-scoped user management`

---

### Task 7: Dono da plataforma

**Files:**
- Create: `controllers/platform/PlatformTenantController.java`, `services/tenant/TenantService.java`, `dto/platform/CreateTenantRequest.java`, `dto/platform/UpdateTenantRequest.java`, `dto/platform/TenantAdminResponse.java`
- Test: `test/.../platform/PlatformTenantIT.java`

**Interfaces:**
- Produces:
  - `CreateTenantRequest(@NotBlank String name, @Valid @NotNull NewAdmin admin)` com `NewAdmin(String name, String email, String password)`
  - `UpdateTenantRequest(String name, Boolean active)`
  - `TenantAdminResponse(UUID id, String name, TenantKindEnum kind, boolean active, Instant createdAt, long memberCount, long elementCount)` — `elementCount` = OLTs + caixas + cabos + clientes, contado com `TenantContext.callAs(id, …)`
  - `GET/POST /api/v1/platform/tenants`, `PATCH /api/v1/platform/tenants/{id}`
  - `TenantService.create(...)` reutilizado pelo plano da demonstração

- [ ] **Step 1: Testes que falham** (`PlatformTenantIT`):
- `nonPlatformUserGets403`.
- `createsTenantWithFirstAdmin`: o admin novo entra e cai no provedor novo, vazio.
- `existingEmailBecomesMembership`.
- `deactivatingTenantBlocksItsUsers`: próxima requisição dos usuários → 401; login → 403 se não houver outro provedor.
- `platformListDoesNotExposeNetworkData`: a resposta só tem os campos de `TenantAdminResponse`.
- `listShowsCounts`.

- [ ] **Step 2: Ver falhar** — `./gradlew test --tests "*PlatformTenantIT"` → FAIL.
- [ ] **Step 3: Implementar.**
- [ ] **Step 4: Suíte inteira** — `./gradlew test` → PASS.
- [ ] **Step 5: Docs + commit sugerido** — `API.md`, `docs/SPECS.md`, `CLAUDE.md` (modelo de provedores; branch atual). `feat: platform owner manages tenants`

---

## Depois deste plano

- Rodar o backend com `API_DOCS_ENABLED=true` e o `npm run api:types` no frontend.
- Plano do frontend: `GeoFiber/docs/superpowers/plans/2026-11-24-varios-provedores-front.md`.
- Plano da demonstração (backend + front): `docs/superpowers/plans/2026-12-03-demonstracao.md` (no repositório do frontend).
