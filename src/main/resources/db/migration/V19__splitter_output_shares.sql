-- Splitter desbalanceado (RN-48): a porcentagem do sinal que sai por cada saída. Só nas saídas; nula no
-- balanceado e nos desbalanceados antigos, cadastrados antes desta regra.
ALTER TABLE splitter_port ADD COLUMN share_percent DOUBLE PRECISION
    CHECK (share_percent IS NULL OR (share_percent > 0 AND share_percent < 100));
