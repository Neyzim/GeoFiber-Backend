-- Papel VIEWER: vê a rede do provedor, mas não altera nada (RN-43, RT-15).
ALTER TABLE tenant_membership DROP CONSTRAINT tenant_membership_role_check;
ALTER TABLE tenant_membership ADD CONSTRAINT tenant_membership_role_check
    CHECK (role IN ('ADMIN', 'MEMBER', 'VIEWER'));
