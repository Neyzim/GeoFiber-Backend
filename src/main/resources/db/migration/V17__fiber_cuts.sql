-- Sangria (RN-46): a fibra cortada numa caixa de passagem vira dois registros ("pedaços") do mesmo
-- cabo, tubo, número e cor. start_box_id/end_box_id dizem de onde a onde o pedaço vai; nulo = o
-- início/fim do próprio cabo. Sem UPDATE em fiber/fiber_termination (ver V11).
ALTER TABLE fiber ADD COLUMN start_box_id UUID REFERENCES network_box(id);
ALTER TABLE fiber ADD COLUMN end_box_id UUID REFERENCES network_box(id);

ALTER TABLE fiber DROP CONSTRAINT uq_fiber_absolute_number;
ALTER TABLE fiber DROP CONSTRAINT uq_fiber_tube_number;
ALTER TABLE fiber ADD CONSTRAINT uq_fiber_absolute_number
    UNIQUE NULLS NOT DISTINCT (cable_id, absolute_number, start_box_id);
ALTER TABLE fiber ADD CONSTRAINT uq_fiber_tube_number
    UNIQUE NULLS NOT DISTINCT (tube_id, number_in_tube, start_box_id);
