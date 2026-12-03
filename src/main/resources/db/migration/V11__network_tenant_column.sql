-- Vários provedores: cada linha de rede pertence a um provedor. Os dados que já existiam vão para
-- o provedor inicial (V9). O padrão vem do provedor da transação (app.tenant_id, ver V12).
-- Sem UPDATE: o ADD COLUMN com DEFAULT preenche as linhas existentes sem disparar triggers. Um UPDATE
-- em fiber/fiber_termination deixaria os triggers adiados (V2) pendentes e o ALTER TABLE seguinte
-- falharia ("pending trigger events") em banco com dados.

ALTER TABLE network_box ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE network_box ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE network_box ADD CONSTRAINT fk_network_box_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_network_box_tenant ON network_box (tenant_id);

ALTER TABLE network_cable ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE network_cable ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE network_cable ADD CONSTRAINT fk_network_cable_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_network_cable_tenant ON network_cable (tenant_id);

ALTER TABLE network_olt ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE network_olt ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE network_olt ADD CONSTRAINT fk_network_olt_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_network_olt_tenant ON network_olt (tenant_id);

ALTER TABLE olt_port ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE olt_port ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE olt_port ADD CONSTRAINT fk_olt_port_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_olt_port_tenant ON olt_port (tenant_id);

ALTER TABLE loose_tube ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE loose_tube ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE loose_tube ADD CONSTRAINT fk_loose_tube_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_loose_tube_tenant ON loose_tube (tenant_id);

ALTER TABLE fiber ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE fiber ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE fiber ADD CONSTRAINT fk_fiber_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_fiber_tenant ON fiber (tenant_id);

ALTER TABLE cable_attachment ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE cable_attachment ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE cable_attachment ADD CONSTRAINT fk_cable_attachment_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_cable_attachment_tenant ON cable_attachment (tenant_id);

ALTER TABLE tray ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE tray ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE tray ADD CONSTRAINT fk_tray_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_tray_tenant ON tray (tenant_id);

ALTER TABLE splitter ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE splitter ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE splitter ADD CONSTRAINT fk_splitter_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_splitter_tenant ON splitter (tenant_id);

ALTER TABLE splitter_port ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE splitter_port ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE splitter_port ADD CONSTRAINT fk_splitter_port_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_splitter_port_tenant ON splitter_port (tenant_id);

ALTER TABLE service_port ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE service_port ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE service_port ADD CONSTRAINT fk_service_port_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_service_port_tenant ON service_port (tenant_id);

ALTER TABLE fiber_termination ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE fiber_termination ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE fiber_termination ADD CONSTRAINT fk_fiber_termination_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_fiber_termination_tenant ON fiber_termination (tenant_id);

ALTER TABLE optical_connection ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE optical_connection ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE optical_connection ADD CONSTRAINT fk_optical_connection_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_optical_connection_tenant ON optical_connection (tenant_id);

ALTER TABLE splice ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE splice ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE splice ADD CONSTRAINT fk_splice_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_splice_tenant ON splice (tenant_id);

ALTER TABLE customer ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE customer ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE customer ADD CONSTRAINT fk_customer_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_customer_tenant ON customer (tenant_id);

ALTER TABLE customer_status_history ADD COLUMN tenant_id UUID NOT NULL DEFAULT '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
ALTER TABLE customer_status_history ALTER COLUMN tenant_id SET DEFAULT current_setting('app.tenant_id', true)::uuid;
ALTER TABLE customer_status_history ADD CONSTRAINT fk_customer_status_history_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id) ON DELETE CASCADE;
CREATE INDEX ix_customer_status_history_tenant ON customer_status_history (tenant_id);

-- Código de contrato é único dentro do provedor, não no sistema todo.
ALTER TABLE customer DROP CONSTRAINT customer_contract_code_key;
ALTER TABLE customer ADD CONSTRAINT uq_customer_tenant_contract UNIQUE (tenant_id, contract_code);
