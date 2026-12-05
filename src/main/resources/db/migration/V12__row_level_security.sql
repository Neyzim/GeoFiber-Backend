-- Vários provedores, segunda barreira: Row Level Security.
-- A aplicação, no início de cada transação com provedor, roda
--   select set_config('app.tenant_id', '<provedor>', true); SET LOCAL ROLE geofiber_tenant;
-- O papel geofiber_tenant não pula RLS (nem o dono da tabela pula, por causa do FORCE). Sem provedor na
-- transação, a política não devolve nada. NULLIF: depois de uma transação, a variável volta a '' (não nulo).

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'geofiber_tenant') THEN
        CREATE ROLE geofiber_tenant NOLOGIN NOBYPASSRLS;
    END IF;
    -- Já membro (papel criado antes por um superusuário, ver docs/PUBLICAR.md): não concede de novo,
    -- porque conceder exige ADMIN OPTION.
    IF NOT pg_has_role(CURRENT_USER, 'geofiber_tenant', 'MEMBER') THEN
        EXECUTE format('GRANT geofiber_tenant TO %I', CURRENT_USER);
    END IF;
END
$$;

GRANT USAGE ON SCHEMA public TO geofiber_tenant;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO geofiber_tenant;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO geofiber_tenant;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO geofiber_tenant;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO geofiber_tenant;

ALTER TABLE network_box ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE network_box ENABLE ROW LEVEL SECURITY;
ALTER TABLE network_box FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON network_box
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE network_cable ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE network_cable ENABLE ROW LEVEL SECURITY;
ALTER TABLE network_cable FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON network_cable
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE network_olt ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE network_olt ENABLE ROW LEVEL SECURITY;
ALTER TABLE network_olt FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON network_olt
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE olt_port ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE olt_port ENABLE ROW LEVEL SECURITY;
ALTER TABLE olt_port FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON olt_port
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE loose_tube ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE loose_tube ENABLE ROW LEVEL SECURITY;
ALTER TABLE loose_tube FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON loose_tube
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE fiber ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE fiber ENABLE ROW LEVEL SECURITY;
ALTER TABLE fiber FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON fiber
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE cable_attachment ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE cable_attachment ENABLE ROW LEVEL SECURITY;
ALTER TABLE cable_attachment FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON cable_attachment
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE tray ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE tray ENABLE ROW LEVEL SECURITY;
ALTER TABLE tray FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tray
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE splitter ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE splitter ENABLE ROW LEVEL SECURITY;
ALTER TABLE splitter FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON splitter
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE splitter_port ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE splitter_port ENABLE ROW LEVEL SECURITY;
ALTER TABLE splitter_port FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON splitter_port
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE service_port ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE service_port ENABLE ROW LEVEL SECURITY;
ALTER TABLE service_port FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON service_port
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE fiber_termination ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE fiber_termination ENABLE ROW LEVEL SECURITY;
ALTER TABLE fiber_termination FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON fiber_termination
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE optical_connection ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE optical_connection ENABLE ROW LEVEL SECURITY;
ALTER TABLE optical_connection FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON optical_connection
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE splice ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE splice ENABLE ROW LEVEL SECURITY;
ALTER TABLE splice FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON splice
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE customer ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE customer ENABLE ROW LEVEL SECURITY;
ALTER TABLE customer FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON customer
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE customer_status_history ALTER COLUMN tenant_id SET DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid;
ALTER TABLE customer_status_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE customer_status_history FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON customer_status_history
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

