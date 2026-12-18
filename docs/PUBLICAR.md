# Publicar o GeoFiber — instruções para o backend

Este documento diz o que configurar no servidor para colocar o backend no ar junto do frontend, sem
expor dados nem detalhes internos. As regras da API estão em `docs/API.md`; os requisitos técnicos em
`docs/SPECS.md` (RT-06 e RT-14). O lado do front está em `docs/CONFIGURACAO.md` do frontend, seção "Publicar".

Há dois jeitos: **servidor próprio** (seções 1–7, para uso real) e **de graça** (seção 8, Supabase +
Render + Netlify, para testar e mostrar).

## 1. Como fica no ar

```
navegador ──https──▶ proxy (nginx, Caddy…) ──┬─▶ arquivos do front (dist/geofiber/browser)
                                              └─▶ /api/  →  backend em 127.0.0.1:8080  →  PostgreSQL (só local)
```

- Front e API no **mesmo endereço** (`https://geofiber.seudominio.com.br` e `.../api/v1`). O build de
  produção do front já chama `/api/v1`. Assim o cookie da sessão (`Secure`, `SameSite=Strict`,
  `Path=/api/v1/auth`) funciona e não há CORS entre domínios.
- Só o proxy fica aberto para a internet (portas 80 e 443). Backend e banco escutam só na própria
  máquina.

## 2. Variáveis de ambiente de produção

Use variáveis do sistema (ou um `.env` fora do repositório, legível só pelo usuário do serviço).
Modelo pronto: `deploy/backend.env.example` → copie para `/etc/geofiber/backend.env` (`chmod 600`).

| Variável | Valor em produção |
|---|---|
| `DATABASE_URL` | `jdbc:postgresql://127.0.0.1:5432/geofiber` |
| `DATABASE_USERNAME` / `DATABASE_PASSWORD` | usuário próprio da aplicação, senha forte (não use `postgres`) |
| `GEOFIBER_JWT_SECRET` | chave aleatória de 48 bytes ou mais: `openssl rand -base64 48`. Nunca a mesma do desenvolvimento. Trocar a chave derruba todas as sessões. |
| `CORS_ALLOWED_ORIGINS` | o endereço do site, ex.: `https://geofiber.seudominio.com.br` |
| `ADMIN_EMAIL` / `ADMIN_PASSWORD` / `ADMIN_NAME` | só na **primeira** subida (cria o administrador quando não há usuários). Depois, remova a senha do ambiente. |
| `API_DOCS_ENABLED` | **não defina** (ou `false`). Swagger e `/v3/api-docs` respondem `404`. |
| `DEMO_ENABLED` | `true` só no deploy de portfólio/demonstração (botão "Experimentar sem cadastro": sandbox de 24 h, 5 por endereço por hora, 50 ativos, limpeza a cada hora). Ausente ou `false`: `/demo/sessions` responde `404`. O limite por endereço é em memória, por instância, e precisa de `SERVER_FORWARD_HEADERS_STRATEGY=native` atrás do proxy (como o limite de login). |
| `SERVER_ADDRESS` | `127.0.0.1` (o backend não aceita conexão de fora, só do proxy) |
| `SERVER_FORWARD_HEADERS_STRATEGY` | `native`: o backend passa a ler o IP real do cliente no `X-Forwarded-For` do proxy. O limite de login (5 erros em 15 min por e-mail + origem) depende disso; sem ele, todos parecem vir do proxy e a contagem fica só por e-mail. |

> Na máquina de desenvolvimento, `API_DOCS_ENABLED=true` no `.env` (o `npm run api:types` do front lê
> `/v3/api-docs`). Já está no `.env.example`.

## 3. Banco de dados

- **Não publique a porta do Postgres.** O `docker-compose.yml` usa `ports: ${postgres_ports}`. Use
  `postgres_ports=127.0.0.1:5432:5432` (só a máquina; já é o valor do `.env.example`). Com
  `5432:5432`, o banco fica aberto para a internet — o Docker ignora o firewall da máquina (ufw).
- A imagem está fixada em `postgis/postgis:18-3.7` no `docker-compose.yml`. Não volte para
  `postgis/postgis` sem versão: uma atualização automática pode mudar o PostgreSQL de versão e o banco
  não sobe (os dados de uma versão maior não abrem em outra). Para trocar de versão maior, faça
  `pg_dump` → banco novo → `pg_restore`.
  - Os testes (Testcontainers, `support/PostgisContainerConfig`) usam a mesma imagem. Ao trocar a
    versão aqui, troque lá também.
- Crie um usuário próprio para a aplicação (o `postgres_username` do compose é o superusuário):

  ```sql
  CREATE USER geofiber_app WITH PASSWORD '<senha forte>';
  GRANT ALL ON SCHEMA public TO geofiber_app;      -- o Flyway cria as tabelas com ele
  ALTER DATABASE geofiber OWNER TO geofiber_app;
  ```

  A extensão PostGIS é criada pela migração V1; se o usuário da aplicação não puder criá-la, rode
  `CREATE EXTENSION IF NOT EXISTS postgis;` uma vez como superusuário antes da primeira subida.
- **Isolamento entre provedores (V12):** a migração cria o papel `geofiber_tenant` (sem login, não pula
  Row Level Security) e o concede ao usuário da aplicação; a cada transação a aplicação entra nesse papel.
  Para isso o usuário da aplicação precisa de `CREATEROLE` **na primeira subida com a V12**. Se não quiser
  dar essa permissão, crie o papel antes, como superusuário:

  ```sql
  CREATE ROLE geofiber_tenant NOLOGIN NOBYPASSRLS;
  GRANT geofiber_tenant TO geofiber_app;  -- PostgreSQL 16+: ... TO geofiber_app WITH SET TRUE;
  ```

  No PostgreSQL 16+, quem cria um papel sem ser superusuário vira membro dele **sem** a opção SET, e aí
  o `SET ROLE` falha com `permission denied to set role "geofiber_tenant"`. A V14 concede o SET ao usuário
  da migração; se o papel foi criado por outro usuário, conceda à mão com `WITH SET TRUE`.

  Conferir depois de subir: `SELECT relname, relforcerowsecurity FROM pg_class WHERE relname = 'network_box';`
  deve mostrar `t`.
- O Flyway aplica as migrações ao subir (`ddl-auto=validate`). Faça backup antes de publicar uma
  versão com migração nova.
- Backup diário: `pg_dump -Fc geofiber > geofiber-AAAA-MM-DD.dump`, guardado fora do servidor.

## 4. Gerar e rodar o backend

```bash
./gradlew bootJar                       # gera build/libs/geofiber-backend-0.0.1-SNAPSHOT.jar (Java 17)
java -jar build/libs/geofiber-backend-0.0.1-SNAPSHOT.jar
```

Rode como serviço com um usuário sem privilégios, reinício automático e as variáveis da seção 2.
Com systemd, a unidade pronta está em `deploy/geofiber-backend.service`:

```bash
sudo useradd --system --home /opt/geofiber --shell /usr/sbin/nologin geofiber
sudo mkdir -p /opt/geofiber /etc/geofiber
sudo cp build/libs/geofiber-backend-0.0.1-SNAPSHOT.jar /opt/geofiber/geofiber-backend.jar
sudo install -o geofiber -g geofiber -m 600 deploy/backend.env.example /etc/geofiber/backend.env
sudo nano /etc/geofiber/backend.env                     # preencher
sudo cp deploy/geofiber-backend.service /etc/systemd/system/
sudo systemctl daemon-reload && sudo systemctl enable --now geofiber-backend
journalctl -u geofiber-backend -f                       # acompanhar a subida (Flyway, admin)
```

Para publicar uma versão nova: backup do banco, copiar o jar novo por cima e
`sudo systemctl restart geofiber-backend`. O limite de login fica em memória: zera ao reiniciar e vale para uma instância
só. Com mais de uma instância, cada uma conta separado.

## 5. Proxy reverso (exemplo com nginx)

```nginx
server {
    listen 80;
    server_name geofiber.seudominio.com.br;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl http2;
    server_name geofiber.seudominio.com.br;

    ssl_certificate     /etc/letsencrypt/live/geofiber.seudominio.com.br/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/geofiber.seudominio.com.br/privkey.pem;

    add_header Strict-Transport-Security "max-age=31536000" always;
    add_header X-Content-Type-Options "nosniff" always;
    add_header X-Frame-Options "DENY" always;
    add_header Referrer-Policy "same-origin" always;
    server_tokens off;

    root /var/www/geofiber/browser;      # conteúdo de dist/geofiber/browser do front

    location /api/ {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        client_max_body_size 20m;        # importação de KMZ grande vira um JSON grande
    }

    # Só a API: nada de Swagger nem actuator pelo proxy, mesmo que alguém ligue por engano.
    location ~ ^/(swagger-ui|v3/api-docs|actuator) { return 404; }

    location / {
        try_files $uri $uri/ /index.html;   # rotas do app (/entrar, /importar, /caixas/...)
    }
}
```

O certificado pode vir do Let's Encrypt (`certbot --nginx`). Sem https, o navegador recusa o cookie
`Secure` e ninguém consegue continuar conectado.

## 6. O que já foi feito no código (revisão de 2026-11-22)

- Swagger e OpenAPI desligados por padrão (`springdoc.*` em `application.properties`, chave
  `API_DOCS_ENABLED`). Teste: `docs/OpenApiDisabledIT`.
- Limite de login: `security/LoginAttemptLimiter` + `controllers/auth/TooManyLoginAttemptsException`;
  5 senhas erradas em 15 min → `429` com `Retry-After` por 15 min. Testes: `LoginAttemptLimiterTest`
  e `AuthIT.fiveWrongPasswordsBlockTheLoginForFifteenMinutes`.
- Já estava certo: erros 500 sem detalhe interno, cookie `HttpOnly`/`Secure`/`SameSite=Strict`,
  refresh guardado só como SHA-256, mensagem única para e-mail inexistente e senha errada, `.env`
  fora do Git, usuários só para `ADMIN`.

## 7. Conferência antes de abrir para os técnicos

- [ ] `docker ps` mostra o banco como `127.0.0.1:5432->5432/tcp` (não `0.0.0.0`).
- [ ] `https://…/swagger-ui.html` e `https://…/v3/api-docs` respondem `404`.
- [ ] `http://…` redireciona para `https://…`.
- [ ] De outra máquina, a porta `5432` (banco) e a `8080` (backend) **não** respondem.
- [ ] Entrar, recarregar a página e continuar conectado (o cookie funcionou).
- [ ] 6 senhas erradas seguidas mostram "Muitas tentativas de entrar…"; outro usuário continua entrando.
- [ ] `GEOFIBER_JWT_SECRET` e a senha do banco são diferentes das do desenvolvimento.
- [ ] `ADMIN_PASSWORD` saiu do ambiente depois da primeira subida.
- [ ] Backup do banco rodou e foi restaurado uma vez num banco de teste.

## 8. Publicar de graça — Supabase + Render + Netlify

Para **testar e mostrar** o GeoFiber sem pagar servidor. Para uso real pelos técnicos (sempre ligado,
banco fechado para a internet), use as seções 1–7.

### 8.1 Como fica no ar

```
navegador ──https──▶ Netlify ──┬─▶ arquivos do front (dist/geofiber/browser)
                               └─▶ /api/*  →  Render (backend, Docker)  →  Supabase (PostgreSQL + PostGIS)
```

- O navegador só enxerga o endereço da Netlify. O arquivo `public/_redirects` do front encaminha
  `/api/*` para o Render, então o cookie da sessão (`Secure`, `SameSite=Strict`) funciona como no
  servidor próprio (seções 1–7), sem CORS.
- Supabase em **East US (North Virginia)** e Render em **Virginia**, lado a lado. Cada requisição faz
  várias consultas ao banco: a distância backend ↔ banco pesa mais que a distância navegador ↔ backend
  (o Render gratuito não tem região no Brasil).

### 8.2 Supabase (banco)

1. Crie um projeto em <https://supabase.com>, região **East US (North Virginia)**. Guarde a senha do
   banco (forte, gerada pelo próprio painel).
2. No projeto, botão **Connect** → aba **Session pooler**. A string mostrada é parecida com:

   ```
   postgresql://postgres.abcdefghijkl:[YOUR-PASSWORD]@aws-0-us-east-1.pooler.supabase.com:5432/postgres
   ```

   Dela saem as variáveis do Render:

   | Variável | Valor |
   |---|---|
   | `DATABASE_URL` | `jdbc:postgresql://aws-0-us-east-1.pooler.supabase.com:5432/postgres?sslmode=require` (host da sua string) |
   | `DATABASE_USERNAME` | `postgres.abcdefghijkl` (com o ponto e a referência do projeto) |
   | `DATABASE_PASSWORD` | a senha do banco |

> **Não use** *Direct connection* (`db.<ref>.supabase.co`, só IPv6: o Render não alcança) nem
> *Transaction pooler* (porta **6543**: quebra o Flyway e os prepared statements). Só **Session pooler,
> porta 5432**.

Não é preciso criar tabelas nem ativar o PostGIS: na primeira subida o Flyway roda V1..Vn, e a V1 cria a
extensão. O usuário `postgres` do Supabase pode criar papéis, então a V12 cria sozinha o papel
`geofiber_tenant`, que isola os provedores (Row Level Security), e a V14 dá a ele a opção SET que o
PostgreSQL 16+ não dá sozinho (sem ela o backend não sobe: `permission denied to set role
"geofiber_tenant"`).

### 8.3 Render (backend)

1. Suba o código para o GitHub. O `render.yaml` publica a branch **`master`**: o deploy acontece quando
   ela recebe o código (merge da branch de trabalho).
2. Em <https://render.com>: **New → Blueprint**, escolha o repositório. O Render lê o `render.yaml` e
   cria o serviço `geofiber-backend` (Docker, plano free, Virginia).
3. Preencha as variáveis marcadas para o painel:

   | Variável | Valor |
   |---|---|
   | `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | da seção 8.2 |
   | `GEOFIBER_JWT_SECRET` | `openssl rand -base64 48` — nunca a do desenvolvimento |
   | `CORS_ALLOWED_ORIGINS` | endereço da Netlify, ex.: `https://geofiber.netlify.app` |
   | `ADMIN_EMAIL` / `ADMIN_PASSWORD` | administrador criado na primeira subida |

   Já vêm do `render.yaml`: `DB_POOL_SIZE=5` (o pooler do Supabase limita conexões),
   `SERVER_FORWARD_HEADERS_STRATEGY=native`, `ADMIN_NAME`. **Não** crie `API_DOCS_ENABLED`.
   Para o portfólio, crie `DEMO_ENABLED=true` (liga o "Experimentar sem cadastro": sandbox de 24 h, 5 por
   endereço por hora, 50 ativos; limpeza a cada hora). O limite por endereço é em memória e por instância
   (o plano free tem uma só).

   > **⚠ Confira antes de ligar `DEMO_ENABLED`: o endereço do visitante atrás da Netlify.**
   > O pedido passa por dois proxies (Netlify → Render). O `SERVER_FORWARD_HEADERS_STRATEGY=native` só
   > troca o endereço pelo do `X-Forwarded-For` quando o proxy anterior é considerado interno; o da Netlify
   > pode não ser. Aí `getRemoteAddr()` devolve o endereço da Netlify, e o limite por endereço (demonstração:
   > 5 por hora; login: 5 erros em 15 min) passa a valer para **todos os visitantes juntos** — a 6ª
   > demonstração do site inteiro na hora já responde `429`.
   > **O que fazer:** com o backend no ar, registre (log temporário) o `request.getRemoteAddr()` de um pedido
   > feito pelo site e compare com o seu IP. Se vier o da Netlify, configure
   > `server.tomcat.remoteip.internal-proxies` (variável `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES`) para
   > aceitar os proxies da Netlify, ou leia o cabeçalho de IP do cliente que a Netlify envia
   > (`x-nf-client-connection-ip`). Só então crie `DEMO_ENABLED=true`.
4. Acompanhe os **Logs** da primeira subida: migrações do Flyway, administrador criado e
   `Started GeofiberBackendApplication`.
5. Depois de entrar uma vez, **apague `ADMIN_PASSWORD`** das variáveis.

Se o nome `geofiber-backend` estiver ocupado, o Render dá outro endereço `*.onrender.com`: troque-o no
`public/_redirects` do front.

### 8.4 Netlify (front)

1. Em <https://netlify.com>: **Add new site → Import an existing project**, repositório do front.
2. Build command `npm run build`; publish directory `dist/geofiber/browser`.
3. O `public/_redirects` vai junto no build. Confira nele o endereço do Render.
4. Copie o endereço do site para `CORS_ALLOWED_ORIGINS` no Render.

### 8.5 Conferência

- [ ] Acordar o backend (8.6) e entrar pelo endereço da Netlify.
- [ ] Recarregar a página e continuar conectado (o cookie passou pelo proxy).
- [ ] Abrir direto uma rota do app (ex.: `/caixas/...`) e recarregar: o app carrega, não dá 404.
- [ ] `https://geofiber-backend.onrender.com/v3/api-docs` e `/swagger-ui.html` respondem `404`.

### 8.6 Limitações do plano gratuito

- **Cold start.** O Render desliga o backend após 15 min sem requisições; a volta leva ~1 min. O proxy
  da Netlify desiste antes disso (~26 s), então a primeira chamada pelo site pode falhar com erro 502/504.
  Antes de usar, **acorde o backend** abrindo `https://geofiber-backend.onrender.com/api/v1/boxes` no
  navegador e espere qualquer resposta (`401` é o esperado); depois use o site normalmente.
- **Supabase pausa** o projeto após 7 dias sem uso. O backend passa a falhar ao subir (erro de conexão
  nos logs do Render). Reative no painel do Supabase (**Restore project**) e, no Render,
  **Manual Deploy → Restart service**.
- Banco até **500 MB**; o Render dá 512 MB de memória (a imagem limita o heap da JVM a 60%).
- **Sem backup baixável** no plano gratuito. Faça à mão, com um `pg_dump` da mesma versão maior do
  Postgres do projeto (veja em *Settings → Infrastructure*), usando a string do Session pooler:

  ```bash
  docker run --rm -v "$PWD:/out" postgres:17 pg_dump -Fc -f /out/geofiber-AAAA-MM-DD.dump \
    "postgresql://postgres.<ref>:<senha>@aws-0-us-east-1.pooler.supabase.com:5432/postgres?sslmode=require"
  ```

- **Limite de login** (5 erros em 15 min por e-mail + origem): atrás de dois proxies (Netlify → Render),
  a origem vista pode ser a da Netlify. Para testes, a contagem por e-mail basta. Veja o aviso da seção 8.3
  antes de ligar a demonstração, que usa o mesmo endereço.
- O endereço `*.onrender.com` responde direto da internet, sem passar pela Netlify. Swagger fica
  desligado e toda a API exige login, mas não há o filtro do nginx do servidor próprio (seções 1–7).
- O banco do Supabase aceita conexões da internet (protegido por senha e SSL), ao contrário do
  servidor próprio (seções 1–7). Use senha forte e não a reaproveite.
