-- Histórico de alterações: um gatilho em cada tabela da rede grava a linha antes/depois em audit_change,
-- com provedor, usuário (app.user_id) e id da transação (agrupa uma ação). Só inserção pela aplicação.
--
-- Não grava quando: não há app.tenant_id (trabalho sem provedor, como a limpeza agendada);
-- app.audit_off = 'on' na transação (rede de exemplo, "Começar de novo" e exclusão de demonstração,
-- adoção de linhas antigas na subida); o tenant_id da linha difere de app.tenant_id (dono da plataforma
-- mexendo em outro provedor); UPDATE sem mudança.

CREATE TABLE audit_change (
    id BIGSERIAL PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES tenant(id) ON DELETE CASCADE,
    tx_id BIGINT NOT NULL,
    changed_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    user_id UUID,
    table_name TEXT NOT NULL,
    row_id UUID NOT NULL,
    scope_ids UUID[] NOT NULL,
    action TEXT NOT NULL CHECK (action IN ('INSERT', 'UPDATE', 'DELETE')),
    old_row JSONB,
    new_row JSONB
);

CREATE INDEX ix_audit_change_tenant_time ON audit_change (tenant_id, changed_at DESC, tx_id);
CREATE INDEX ix_audit_change_tenant_tx ON audit_change (tenant_id, tx_id);
CREATE INDEX ix_audit_change_scope ON audit_change USING GIN (scope_ids);

ALTER TABLE audit_change ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit_change FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON audit_change
    USING (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('app.tenant_id', true), '')::uuid);

-- A V12 deu UPDATE/DELETE a toda tabela nova (privilégios padrão): o histórico não se altera pela aplicação.
GRANT SELECT, INSERT ON audit_change TO geofiber_tenant;
REVOKE UPDATE, DELETE, TRUNCATE ON audit_change FROM geofiber_tenant;
GRANT USAGE ON SEQUENCE audit_change_id_seq TO geofiber_tenant;
REVOKE SELECT, UPDATE ON SEQUENCE audit_change_id_seq FROM geofiber_tenant;

-- Valor de uma coluna do pai: da tabela viva ou, se o pai já saiu nesta transação, da última foto dele
-- em audit_change. Nomes vêm só de audit_row(), nunca do usuário.
CREATE FUNCTION audit_parent_value(parent_table TEXT, parent_id UUID, parent_column TEXT) RETURNS UUID AS $$
DECLARE
    parent_value UUID;
BEGIN
    IF parent_id IS NULL THEN
        RETURN NULL;
    END IF;
    EXECUTE format('SELECT %I FROM %I WHERE id = $1', parent_column, parent_table) INTO parent_value USING parent_id;
    IF parent_value IS NULL THEN
        SELECT (COALESCE(change.old_row, change.new_row) ->> parent_column)::uuid INTO parent_value
        FROM audit_change change
        WHERE change.tx_id = txid_current()
          AND change.table_name = parent_table
          AND change.row_id = parent_id
        ORDER BY change.id DESC
        LIMIT 1;
    END IF;
    RETURN parent_value;
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION audit_row() RETURNS trigger AS $$
DECLARE
    current_tenant UUID := NULLIF(current_setting('app.tenant_id', true), '')::uuid;
    old_data JSONB;
    new_data JSONB;
    row_data JSONB;
    row_uuid UUID;
    scope UUID[];
BEGIN
    IF current_tenant IS NULL OR current_setting('app.audit_off', true) = 'on' THEN
        RETURN NULL;
    END IF;
    IF TG_OP <> 'INSERT' THEN
        old_data := to_jsonb(OLD);
    END IF;
    IF TG_OP <> 'DELETE' THEN
        new_data := to_jsonb(NEW);
    END IF;
    row_data := COALESCE(new_data, old_data);
    IF (row_data ->> 'tenant_id')::uuid IS DISTINCT FROM current_tenant
        OR (old_data IS NOT NULL AND (old_data ->> 'tenant_id')::uuid IS DISTINCT FROM current_tenant) THEN
        RETURN NULL;
    END IF;
    IF TG_OP = 'UPDATE' AND old_data = new_data THEN
        RETURN NULL;
    END IF;

    row_uuid := (row_data ->> 'id')::uuid;
    -- A própria linha e os donos que ela carrega (antes e depois, se mudou de dono).
    scope := ARRAY[row_uuid] || ARRAY(
        SELECT DISTINCT (snapshot ->> owner_column)::uuid
        FROM unnest(ARRAY[old_data, new_data]) AS snapshot,
             unnest(ARRAY['cable_id', 'box_id', 'olt_id', 'tube_id', 'splitter_id', 'fiber_id', 'tray_id',
                          'customer_id']) AS owner_column
        WHERE snapshot IS NOT NULL
          AND snapshot ->> owner_column IS NOT NULL
          AND (snapshot ->> owner_column)::uuid <> row_uuid
    );
    -- Um nível acima: a ponta aparece no histórico do cabo, a porta do splitter no da caixa.
    IF TG_TABLE_NAME = 'fiber_termination' THEN
        scope := scope || ARRAY(
            SELECT DISTINCT audit_parent_value('fiber', (snapshot ->> 'fiber_id')::uuid, 'cable_id')
            FROM unnest(ARRAY[old_data, new_data]) AS snapshot
            WHERE snapshot IS NOT NULL
        );
    ELSIF TG_TABLE_NAME = 'splitter_port' THEN
        scope := scope || ARRAY(
            SELECT DISTINCT audit_parent_value('splitter', (snapshot ->> 'splitter_id')::uuid, 'box_id')
            FROM unnest(ARRAY[old_data, new_data]) AS snapshot
            WHERE snapshot IS NOT NULL
        );
    END IF;
    scope := ARRAY(
        SELECT owner_id FROM unnest(scope) WITH ORDINALITY AS listed(owner_id, ord)
        WHERE owner_id IS NOT NULL
        GROUP BY owner_id
        ORDER BY min(ord)
    );

    INSERT INTO audit_change (tenant_id, tx_id, user_id, table_name, row_id, scope_ids, action, old_row, new_row)
    VALUES (current_tenant, txid_current(), NULLIF(current_setting('app.user_id', true), '')::uuid,
            TG_TABLE_NAME, row_uuid, scope, TG_OP, old_data, new_data);
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

DO $$
DECLARE
    audited TEXT;
BEGIN
    FOREACH audited IN ARRAY ARRAY['network_olt', 'olt_port', 'network_box', 'tray', 'splice', 'splitter',
                                   'splitter_port', 'service_port', 'optical_connection', 'network_cable',
                                   'cable_attachment', 'loose_tube', 'fiber', 'fiber_termination', 'customer',
                                   'tenant_membership'] LOOP
        EXECUTE format('CREATE TRIGGER audit_row_change AFTER INSERT OR UPDATE OR DELETE ON %I '
                       'FOR EACH ROW EXECUTE FUNCTION audit_row()', audited);
    END LOOP;
END
$$;
