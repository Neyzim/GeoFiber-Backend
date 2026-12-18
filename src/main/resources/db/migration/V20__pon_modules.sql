-- Módulo da porta PON (RN-49): catálogo de módulos (SFP) por provedor e o módulo de cada porta. A potência
-- é a mínima da classe (conservador); a sensibilidade é a da ONU da mesma classe. O catálogo nasce com as
-- classes genéricas na primeira leitura (pon_modules_seeded), sob o provedor da requisição.
CREATE TABLE pon_module (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL DEFAULT NULLIF(current_setting('app.tenant_id', true), '')::uuid
        REFERENCES tenant(id) ON DELETE CASCADE,
    name VARCHAR(80) NOT NULL,
    technology VARCHAR(16) NOT NULL CHECK (technology IN ('GPON', 'XGS_PON')),
    budget_class VARCHAR(16) NOT NULL,
    tx_power_dbm DOUBLE PRECISION NOT NULL,
    onu_sensitivity_dbm DOUBLE PRECISION NOT NULL,
    CONSTRAINT uq_pon_module_name UNIQUE (tenant_id, name)
);

ALTER TABLE pon_module ENABLE ROW LEVEL SECURITY;
ALTER TABLE pon_module FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON pon_module
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

ALTER TABLE olt_port ADD COLUMN pon_module_id UUID REFERENCES pon_module(id);
CREATE INDEX ix_olt_port_pon_module ON olt_port (pon_module_id);

ALTER TABLE tenant ADD COLUMN pon_modules_seeded BOOLEAN NOT NULL DEFAULT false;
