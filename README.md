# GeoFiber — Backend

API REST open source para documentar redes FTTH: OLTs, cabos, tubos e fibras, caixas (CTO/CEO/DIO),
bandejas, emendas, conexões, splitters, portas de atendimento e clientes. Vários provedores, cada um com a
própria rede e equipe. A interface fica no repositório `GeoFiber` (Angular).

Stack: Java 17, Spring Boot 4.1 / Hibernate 7, PostgreSQL + PostGIS, Flyway, Gradle, Testcontainers.

## Como rodar

Pré-requisitos: JDK 17 e Docker.

1. Copie `.env.example` para `.env` e preencha (ver "Configuração").
2. Suba o PostgreSQL com PostGIS: `docker compose up -d` (usa as variáveis do `.env`).
3. `./gradlew bootRun` (Windows: `gradlew.bat bootRun`). A API sobe em `http://localhost:8080/api/v1`.
   O Flyway aplica as migrações de `src/main/resources/db/migration` e o Hibernate só valida o schema
   (não cria nem apaga tabelas).

Testes: `./gradlew test`. Os testes de integração sobem um PostGIS próprio via Testcontainers (o Docker
precisa estar rodando); o seu banco local não é tocado.

Medição do rastreio e do impacto numa rede do tamanho de um provedor real (2.048 clientes):
`./gradlew scaleTest` (cerca de 3 minutos; fica fora do `test`). Os tempos saem nas linhas `ESCALA`
do relatório em `build/test-results/scaleTest`.

## Configuração

Variáveis de ambiente ou `.env`:

| Variável | Para quê |
|---|---|
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | Conexão com o banco (no `.env`: `database.link`, `postgres_username`, `postgres_password`; `postgres_db`, `postgres_data` e `postgres_ports` são do `docker compose`). Padrão: `jdbc:postgresql://localhost:5432/geofiber`, usuário `postgres`. |
| `GEOFIBER_JWT_SECRET` | Chave do token, com pelo menos 32 bytes. Obrigatória. |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_NAME` | Primeiro administrador (e dono da plataforma), criado só na primeira subida, quando não há usuário. |
| `CORS_ALLOWED_ORIGINS` | Origens do front, separadas por vírgula. Padrão `http://localhost:4200`. |
| `API_DOCS_ENABLED` | `true` liga o Swagger (`/swagger-ui.html`) e o OpenAPI (`/v3/api-docs`). Desligado por padrão; em produção, deixe sem valor. |
| `DEMO_ENABLED` | `true` liga a demonstração sem cadastro. Padrão `false`. |

## Documentação

| Documento | Para quê |
|---|---|
| [`docs/SPECS.md`](docs/SPECS.md) | O que o sistema garante: regras de negócio (RN) e requisitos técnicos (RT). |
| [`docs/ARQUITETURA.md`](docs/ARQUITETURA.md) | Camadas, banco, modelo de domínio, erros, testes e decisões de modelagem. |
| [`docs/API.md`](docs/API.md) | Guia para quem consome a API: autenticação, modelo, exemplo completo, erros. |
| [`docs/PUBLICAR.md`](docs/PUBLICAR.md) | Colocar no ar: servidor próprio ou de graça (Supabase + Render + Netlify). |
