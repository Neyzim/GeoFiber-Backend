-- Splitter ligado em splitter (RN-47): a entrada do splitter de baixo guarda a saída que a alimenta e a
-- perda da ligação (opcional). Cada saída alimenta uma entrada só (UNIQUE). Excluir a saída solta a entrada.
ALTER TABLE splitter_port ADD COLUMN fed_by_port_id UUID UNIQUE REFERENCES splitter_port(id) ON DELETE SET NULL;
ALTER TABLE splitter_port ADD COLUMN feed_attenuation_db DOUBLE PRECISION;
