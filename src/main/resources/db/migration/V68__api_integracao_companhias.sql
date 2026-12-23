-- API de integracao para companhias aereas: o sistema da companhia envia o BDO e acompanha a entrega sem uma pessoa
-- no meio, com chave de API, e recebe aviso automatico (webhook) quando a etapa muda.

-- O encaminhamento vindo da integracao nao tem bagagem registrada no Milebag (o registro exige foto): bagagem_id
-- passa a aceitar nulo. O painel da companhia segue com JOIN na bagagem, entao esses ainda nao aparecem nele.
ALTER TABLE encaminhamento_entrega ALTER COLUMN bagagem_id DROP NOT NULL;
ALTER TABLE encaminhamento_entrega ADD COLUMN origem VARCHAR(15) NOT NULL DEFAULT 'PAINEL'
    CHECK (origem IN ('PAINEL', 'INTEGRACAO'));
ALTER TABLE encaminhamento_entrega ADD CONSTRAINT ck_encaminhamento_bagagem_do_painel
    CHECK (origem = 'INTEGRACAO' OR bagagem_id IS NOT NULL);
-- Um processo ativo por companhia vindo da integracao: o reenvio do mesmo processo devolve o que ja existe.
CREATE UNIQUE INDEX uk_encaminhamento_integracao_processo ON encaminhamento_entrega (companhia_id, numero_processo)
    WHERE origem = 'INTEGRACAO' AND etapa <> 'CANCELADO';

-- Aviso automatico (outbox): a etapa e mantida pelos gatilhos da V45/V64; o agendador compara com a ultima avisada.
ALTER TABLE encaminhamento_entrega ADD COLUMN etapa_avisada VARCHAR(30);
ALTER TABLE encaminhamento_entrega ADD COLUMN aviso_tentativas INTEGER NOT NULL DEFAULT 0;
ALTER TABLE encaminhamento_entrega ADD COLUMN aviso_proximo_em TIMESTAMPTZ;
-- Etapa nova recomeca as tentativas do aviso: um endereco que ficou fora por horas nao pode calar as etapas seguintes.
CREATE FUNCTION encaminhamento_recomeca_aviso() RETURNS trigger AS $$
BEGIN
    IF NEW.etapa IS DISTINCT FROM OLD.etapa THEN
        NEW.aviso_tentativas := 0;
        NEW.aviso_proximo_em := NULL;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER trg_encaminhamento_recomeca_aviso
    BEFORE UPDATE OF etapa ON encaminhamento_entrega
    FOR EACH ROW EXECUTE FUNCTION encaminhamento_recomeca_aviso();
CREATE INDEX idx_encaminhamento_aviso_pendente ON encaminhamento_entrega (aviso_proximo_em)
    WHERE origem = 'INTEGRACAO' AND etapa_avisada IS DISTINCT FROM etapa;

-- Chaves de API: so o resumo (SHA-256) da chave inteira e guardado; o prefixo identifica a chave na busca e na tela.
-- Sem RLS, como tenant_email_bdo: a chave e procurada antes de se saber a companhia.
CREATE TABLE chave_api_companhia (
    id             UUID PRIMARY KEY,
    companhia_id   UUID NOT NULL REFERENCES tenant (id),
    nome           VARCHAR(100) NOT NULL,
    prefixo        VARCHAR(20) NOT NULL UNIQUE,
    resumo         VARCHAR(64) NOT NULL,
    criada_por     UUID NOT NULL,
    criada_em      TIMESTAMPTZ NOT NULL,
    ultimo_uso_em  TIMESTAMPTZ,
    revogada_por   UUID,
    revogada_em    TIMESTAMPTZ
);
CREATE INDEX idx_chave_api_companhia ON chave_api_companhia (companhia_id);

-- Endereco do aviso automatico de cada companhia. O segredo assina os avisos (HMAC) e por isso fica guardado.
CREATE TABLE webhook_companhia (
    companhia_id   UUID PRIMARY KEY REFERENCES tenant (id),
    url            VARCHAR(500) NOT NULL,
    segredo        VARCHAR(100) NOT NULL,
    atualizado_por UUID NOT NULL,
    atualizado_em  TIMESTAMPTZ NOT NULL
);
