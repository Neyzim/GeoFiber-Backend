# GeoFiber — API

**API REST que documenta redes de fibra óptica (FTTH) e sabe percorrê-las.** Ela guarda cada ligação da rede, da
central até a casa do cliente, e responde: *por onde passa o sinal?* e *quem fica sem internet se este cabo romper?*

![Java 17](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot 4.1](https://img.shields.io/badge/Spring_Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL + PostGIS](https://img.shields.io/badge/PostgreSQL-PostGIS-4169E1?logo=postgresql&logoColor=white)
![Testcontainers](https://img.shields.io/badge/testes-Testcontainers-2496ED?logo=docker&logoColor=white)

### ▶ [Abrir a demonstração](https://geofiber.netlify.app)

Clique em **"Experimentar sem cadastro"** para usar a API pela interface, com uma rede de exemplo só sua. A
hospedagem é gratuita e dorme sem uso: o primeiro acesso pode levar um ou dois minutos.

![Clientes afetados pela parada de uma caixa, calculados pela API](docs/imagens/impacto.jpg)

> A interface fica em **[GeoFiber](https://github.com/Neyzim/GeoFiber)** (Angular), com mais telas e a explicação do produto.

## De 48 segundos para meio segundo

A pergunta "quem fica sem sinal se este cabo parar?" exige percorrer o caminho de **todos** os clientes. A primeira
versão buscava cada passo no banco. Numa rede de teste com 2.048 clientes, isso ficou inviável:

| Consulta | Antes | Depois |
|---|---|---|
| Impacto de um cabo com 1.024 clientes | 48 s · 17.897 consultas SQL | **~0,5 s · 21 consultas** |
| Relatório de ocupação | 42 s | **~0,3 s · 20 consultas** |

**A solução:** carregar a rede do provedor com uma consulta por tabela e percorrê-la em memória. O número de
consultas deixou de crescer com a rede, e um teste falha se algum pedido passar de 30. Tempos medidos na máquina de
desenvolvimento; para repetir, rode `sh ./gradlew scaleTest`.

## Outros desafios técnicos

| Desafio | Como foi resolvido |
|---|---|
| **Um provedor nunca ver dados de outro** | Duas barreiras: o filtro do Hibernate (`@TenantId`) e o *Row Level Security* do PostgreSQL. Se o código esquecer o filtro, o banco ainda bloqueia. |
| **Sessão segura** | JWT de 15 minutos e token de renovação em cookie `HttpOnly`, trocado a cada uso. Reusar um token antigo derruba todas as sessões daquele usuário. No banco fica só o hash dele. |
| **Saber quem mudou o quê** | Gatilhos no banco gravam o histórico. O papel usado nas requisições consegue inserir e ler, mas não alterar nem apagar. |
| **Uma ligação, um só registro** | A ligação é guardada apenas na ponta da fibra, então duas telas não podem discordar sobre ela. |
| **Demonstração aberta ao público** | Cada visitante recebe um provedor isolado, com limite por endereço e limpeza automática após 24 horas. |

## Como funciona

```mermaid
flowchart LR
  F["Interface Angular"] -- "REST /api/v1 + JWT" --> C["Controllers<br/>validação e erros padronizados"]
  C --> S["Services<br/>regras da rede, rastreio e impacto"]
  S --> R["Repositories<br/>JPA + Hibernate Spatial"]
  R --> D[("PostgreSQL + PostGIS<br/>RLS, gatilhos e Flyway")]
```

```mermaid
flowchart LR
  OLT["OLT<br/>central"] -- cabo --> CEO["CEO<br/>caixa de emenda<br/>splitter 1:8"]
  CEO -- cabo --> CTO["CTO<br/>caixa de atendimento<br/>splitter 1:8"]
  CTO --> C1["Cliente"]
  CTO --> C2["Cliente"]
```

- **Banco versionado:** 20 migrações Flyway; o Hibernate só confere o schema, nunca o altera.
- **Erros padronizados** em *Problem Details* (RFC 9457), com mensagens de validação em português.
- **OpenAPI/Swagger**, de onde a interface gera os próprios tipos TypeScript.

## Qualidade

**382 testes automatizados.** Os de integração sobem um PostgreSQL + PostGIS real com Testcontainers, em vez de um
banco simulado. Há testes específicos para o isolamento entre provedores, os papéis de acesso e o número de consultas.

## Rodar na sua máquina

Você precisa do JDK 17 e do Docker.

```bash
git clone https://github.com/Neyzim/GeoFiber-Backend.git
cd GeoFiber-Backend
cp .env.example .env        # preencha as variáveis (tabela abaixo)
docker compose up -d        # PostgreSQL com PostGIS
sh ./gradlew bootRun           # http://localhost:8080/api/v1
```

No Windows, use `gradlew.bat`. Testes: `sh ./gradlew test` (com o Docker aberto; o seu banco local não é tocado).

| Variável | Para quê |
|---|---|
| `postgres_db`, `postgres_username`, `postgres_password`, `postgres_data`, `postgres_ports` | Banco do `docker compose`. O usuário e a senha também servem à API. Exemplos: `postgres_ports=127.0.0.1:5432:5432` (só a sua máquina acessa o banco) e `postgres_data=/var/lib/postgresql/data/pgdata`. |
| `database.link` | Endereço do banco para a API. Padrão: `jdbc:postgresql://localhost:5432/geofiber`. |
| `GEOFIBER_JWT_SECRET` | Chave do token, com pelo menos 32 bytes. **Obrigatória.** |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `ADMIN_NAME` | Primeiro administrador, criado na primeira subida, quando não há usuário. |
| `CORS_ALLOWED_ORIGINS` | Origens da interface, separadas por vírgula. Padrão: `http://localhost:4200`. |
| `API_DOCS_ENABLED` | `true` liga o Swagger em `/swagger-ui.html`. Em produção, deixe sem valor. |
| `DEMO_ENABLED` | `true` liga a demonstração sem cadastro. Padrão: `false`. |

Na hospedagem, o banco também pode vir de `DATABASE_URL`, `DATABASE_USERNAME` e `DATABASE_PASSWORD`.

## Documentação

| Documento | Para quê |
|---|---|
| [Arquitetura](docs/ARQUITETURA.md) | Camadas, modelo de domínio, testes e decisões de modelagem |
| [Especificação](docs/SPECS.md) | Regras de negócio e requisitos técnicos |
| [Guia da API](docs/API.md) | Autenticação, exemplo completo e erros |
| [Publicação](docs/PUBLICAR.md) | Servidor próprio ou hospedagem gratuita |

## Autor

**Flasney Medeiros** · [github.com/Neyzim](https://github.com/Neyzim)
