-- Peso da bagagem encontrada sem etiqueta: dado complementar e opcional, para conferir a bagagem quando a etiqueta se perde.
-- A companhia registra o peso dos volumes na nota de bagagem (Lei 7.565/1986, art. 234); aqui ele so ajuda a conferir.
ALTER TABLE bagagem_encontrada
    ADD COLUMN peso_kg NUMERIC(3, 1) CHECK (peso_kg IS NULL OR peso_kg > 0);
