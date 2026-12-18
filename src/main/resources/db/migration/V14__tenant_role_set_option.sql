-- Corrige a V12 no PostgreSQL 16+ (ex.: Supabase). Quem cria um papel sem ser superusuário vira membro
-- dele com ADMIN, mas sem a opção SET; a V12 via "já é membro" e não concedia de novo. Sem SET, o
-- "SET LOCAL ROLE geofiber_tenant" de cada transação falha com "permission denied to set role".
-- No PostgreSQL 15 ou anterior, ser membro já basta para o SET ROLE.
DO $$
BEGIN
    IF current_setting('server_version_num')::int >= 160000 THEN
        IF NOT pg_has_role(CURRENT_USER, 'geofiber_tenant', 'SET') THEN
            EXECUTE format('GRANT geofiber_tenant TO %I WITH SET TRUE', CURRENT_USER);
        END IF;
    END IF;
END
$$;
