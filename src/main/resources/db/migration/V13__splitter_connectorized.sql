-- Splitter conectorizado (RN-24/RN-25): cada saída vira uma porta de atendimento e não recebe fibra.
-- Splitters que já existem: conectorizado se alguma saída alimenta uma porta de atendimento.
ALTER TABLE splitter ADD COLUMN connectorized boolean NOT NULL DEFAULT false;

-- O FORCE do V12 esconderia as linhas também do dono da tabela (sem provedor na migração);
-- desliga só durante o preenchimento e liga de novo.
ALTER TABLE splitter NO FORCE ROW LEVEL SECURITY;
ALTER TABLE splitter_port NO FORCE ROW LEVEL SECURITY;
ALTER TABLE service_port NO FORCE ROW LEVEL SECURITY;

UPDATE splitter s
SET connectorized = true
WHERE EXISTS (
    SELECT 1
    FROM splitter_port p
    JOIN service_port sp ON sp.splitter_port_id = p.id
    WHERE p.splitter_id = s.id
      AND p.port_direction = 'OUTPUT'
);

ALTER TABLE splitter FORCE ROW LEVEL SECURITY;
ALTER TABLE splitter_port FORCE ROW LEVEL SECURITY;
ALTER TABLE service_port FORCE ROW LEVEL SECURITY;
