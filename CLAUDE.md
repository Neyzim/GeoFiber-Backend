# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Backend de um mapeador de redes FTTH (open source): Java 17, Spring Boot 4.1.2 / Hibernate 7, PostgreSQL + PostGIS, Flyway, Lombok, Gradle. Código em inglês; documentação, mensagens de commit e conversa com o usuário em português.

## Regras do usuário

- **Nunca commitar sem o usuário pedir.** Ele decide quando e o quê commitar. Base de PR: `develop`.
- **Documentação junto com o código:** mudança de comportamento atualiza `docs/SPECS.md` (RN/RT) e, se mexer
  em endpoint, `docs/API.md`. Designs e planos por etapa ficam em `docs/superpowers/` — **só local** (fora do
  Git); nunca citá-los em código ou documento versionado.

## Comandos

```bash
./gradlew build                      # compila e roda todos os testes (Windows: gradlew.bat)
./gradlew test                       # suíte completa — exige Docker rodando (Testcontainers)
./gradlew test --tests "com.geofiber.geofiber_backend.readmodel.ReadModelIT"            # uma classe
./gradlew test --tests "com.geofiber.geofiber_backend.readmodel.ReadModelIT.someMethod" # um método
./gradlew bootRun                    # sobe a API em :8080 (precisa do banco)
docker compose up -d                 # PostGIS local, configurado pelo .env
```

- Swagger UI: `http://localhost:8080/swagger-ui.html`; OpenAPI: `/v3/api-docs`. Desligados por padrão: só respondem com `API_DOCS_ENABLED=true` no `.env` (desenvolvimento).
- Configuração vem de `.env` (importado por `spring.config.import`) ou variáveis `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`, `CORS_ALLOWED_ORIGINS` (padrão `http://localhost:4200`).
- Não há linter configurado.

## Documentação

| Arquivo | Tipo | O que tem |
|---|---|---|
| `README.md` | Entrada | O que é, como rodar, configuração. |
| `docs/SPECS.md` | Funcional | Regras de negócio RN-xx e requisitos técnicos RT-xx. Consulte antes de mudar comportamento. |
| `docs/ARQUITETURA.md` | Arquitetura | Camadas, banco, modelo de domínio, erros, testes, decisões de modelagem (importado abaixo). |
| `docs/API.md` | Contrato | Guia para quem consome a API: fluxo, autenticação, erros, "Para o frontend". |
| `docs/PUBLICAR.md` | Operação | Servidor próprio (seções 1–7) e de graça com Supabase + Render + Netlify (seção 8). |

@docs/ARQUITETURA.md
