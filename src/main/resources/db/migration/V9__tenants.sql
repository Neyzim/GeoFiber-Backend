-- Vários provedores: provedor, vínculo usuário × provedor e provedor da sessão.

CREATE TABLE tenant (
    id UUID PRIMARY KEY,
    name VARCHAR(160) NOT NULL,
    kind VARCHAR(16) NOT NULL DEFAULT 'STANDARD' CHECK (kind IN ('STANDARD', 'SANDBOX')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    expires_at TIMESTAMP WITH TIME ZONE
);

CREATE TABLE tenant_membership (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    tenant_id UUID NOT NULL REFERENCES tenant(id) ON DELETE CASCADE,
    role VARCHAR(16) NOT NULL CHECK (role IN ('ADMIN', 'MEMBER')),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT uq_tenant_membership_user_tenant UNIQUE (user_id, tenant_id)
);

CREATE INDEX ix_tenant_membership_tenant ON tenant_membership (tenant_id);

ALTER TABLE app_user ADD COLUMN platform_admin BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE app_user ADD COLUMN last_tenant_id UUID REFERENCES tenant(id) ON DELETE SET NULL;

ALTER TABLE refresh_token ADD COLUMN tenant_id UUID REFERENCES tenant(id) ON DELETE CASCADE;

-- Dados atuais: tudo passa a ser do provedor inicial; cada usuário vira membro com o papel que tinha.
INSERT INTO tenant (id, name, kind) VALUES ('7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001', 'Provedor principal', 'STANDARD');

INSERT INTO tenant_membership (id, user_id, tenant_id, role)
SELECT gen_random_uuid(), u.id, '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001', u.role FROM app_user u;

UPDATE refresh_token SET tenant_id = '7e9a4c1e-0d6b-4c7f-9a51-3f2a1b000001';
