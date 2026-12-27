-- HU40, parte A: conferencia da etiqueta de cada mala na retirada e na entrega (RD26).
-- Uma linha por mala e momento. A hora de registro, a posicao, a fila offline e a idempotencia sao as da retirada ou do
-- comprovante ao qual a conferencia pertence. Entregas anteriores ficam sem linhas ("sem conferencia"), nunca como erro.
CREATE TABLE conferencia_etiqueta (
    id               UUID PRIMARY KEY,
    tenant_id        UUID NOT NULL,
    entrega_id       UUID NOT NULL REFERENCES entrega (id),
    -- O BDO da mala: o da entrega ou o de uma bagagem carona.
    bdo_id           UUID NOT NULL REFERENCES bdo (id),
    motorista_id     UUID NOT NULL,
    momento          VARCHAR(10) NOT NULL CHECK (momento IN ('RETIRADA', 'ENTREGA')),
    retirada_id      UUID REFERENCES retirada_bagagem (id),
    comprovante_id   UUID REFERENCES comprovante_entrega (id),
    numero_esperado  VARCHAR(50),
    numero_lido      VARCHAR(20),
    -- Sem CHECK na origem: a leitura por RFID entra como valor novo, sem migracao.
    origem           VARCHAR(20) NOT NULL,
    resultado        VARCHAR(15) NOT NULL CHECK (resultado IN ('CONFERE', 'DIVERGENTE', 'NAO_CONFERIDA')),
    motivo           VARCHAR(30),
    complemento      VARCHAR(200),
    data_hora        TIMESTAMPTZ NOT NULL,
    criado_em        TIMESTAMPTZ NOT NULL,
    atualizado_em    TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_conferencia_etapa CHECK (
        (momento = 'RETIRADA' AND retirada_id IS NOT NULL AND comprovante_id IS NULL)
        OR (momento = 'ENTREGA' AND comprovante_id IS NOT NULL AND retirada_id IS NULL)),
    CONSTRAINT ck_conferencia_motivo CHECK (resultado = 'CONFERE' OR motivo IS NOT NULL)
);

CREATE INDEX idx_conferencia_etiqueta_tenant_id ON conferencia_etiqueta (tenant_id);
CREATE INDEX idx_conferencia_etiqueta_entrega_id ON conferencia_etiqueta (entrega_id);
CREATE INDEX idx_conferencia_etiqueta_bdo_id ON conferencia_etiqueta (bdo_id);

ALTER TABLE conferencia_etiqueta ENABLE ROW LEVEL SECURITY;
ALTER TABLE conferencia_etiqueta FORCE ROW LEVEL SECURITY;
CREATE POLICY isolamento_por_tenant ON conferencia_etiqueta
    USING (tenant_id = current_setting('app.current_tenant', true)::uuid)
    WITH CHECK (tenant_id = current_setting('app.current_tenant', true)::uuid);
