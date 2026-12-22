package com.marillia.milebag.business.encaminhamento.model;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Bagagem encontrada encaminhada para uma empresa de entrega (HU37, RF30). Liga a bagagem (da companhia) ao BDO (da
 * empresa), por isso fica sem RLS e nao estende {@code BaseEntity}: o servico filtra sempre pela companhia do token, e
 * a {@code etapa} e escrita pelos triggers da V45 quando a entrega anda.
 */
@Entity
@Table(name = "encaminhamento_entrega")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EncaminhamentoEntrega {

    @Id
    private UUID id;

    /** V68: nulo quando veio da integracao (sem bagagem registrada no Milebag). */
    @Column(name = "bagagem_id", updatable = false)
    private UUID bagagemId;

    @Column(name = "companhia_id", nullable = false, updatable = false)
    private UUID companhiaId;

    @Column(name = "empresa_id", nullable = false, updatable = false)
    private UUID empresaId;

    @Column(name = "bdo_id")
    private UUID bdoId;

    @Column(name = "numero_processo", nullable = false, length = 30)
    private String numeroProcesso;

    @Column(name = "passageiro_nome", nullable = false, length = 200)
    private String passageiroNome;

    @Column(nullable = false, length = 300)
    private String endereco;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private EtapaEntrega etapa;

    @Column(name = "encaminhado_por", nullable = false, updatable = false)
    private UUID encaminhadoPor;

    @Column(name = "encaminhado_em", nullable = false, updatable = false)
    private Instant encaminhadoEm;

    @Column(name = "cancelado_por")
    private UUID canceladoPor;

    @Column(name = "cancelado_em")
    private Instant canceladoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    /** V64: abertura do processo (PIR) pelo passageiro; o prazo da ANAC conta daqui. */
    @Column(name = "processo_aberto_em", nullable = false, updatable = false)
    private Instant processoAbertoEm;

    @Enumerated(EnumType.STRING)
    @Column(name = "tipo_voo", nullable = false, updatable = false, length = 15)
    private TipoVoo tipoVoo;

    /** V64: horas de cada passo do parceiro, gravadas pelo gatilho do banco quando a etapa muda. */
    @Column(name = "coletado_em", insertable = false, updatable = false)
    private Instant coletadoEm;

    @Column(name = "entregue_em", insertable = false, updatable = false)
    private Instant entregueEm;

    @Column(name = "nao_entregue_em", insertable = false, updatable = false)
    private Instant naoEntregueEm;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 15)
    private OrigemEncaminhamento origem = OrigemEncaminhamento.PAINEL;

    /**
     * V68: ultima etapa avisada ao sistema da companhia (aviso automatico); nula antes do primeiro aviso. Os campos do
     * aviso so mudam por UPDATE proprio no repositorio, para nunca regravar a etapa que o gatilho acabou de mudar.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "etapa_avisada", insertable = false, updatable = false, length = 30)
    private EtapaEntrega etapaAvisada;

    @Column(name = "aviso_tentativas", insertable = false, updatable = false)
    private int avisoTentativas;

    public EncaminhamentoEntrega(
            UUID bagagemId, UUID companhiaId, UUID empresaId, UUID bdoId, String numeroProcesso, String passageiroNome, String endereco,
            UUID encaminhadoPor, Instant agora) {
        this(bagagemId, companhiaId, empresaId, bdoId, numeroProcesso, passageiroNome, endereco, encaminhadoPor, agora, agora,
                TipoVoo.DOMESTICO);
    }

    public EncaminhamentoEntrega(
            UUID bagagemId, UUID companhiaId, UUID empresaId, UUID bdoId, String numeroProcesso, String passageiroNome, String endereco,
            UUID encaminhadoPor, Instant agora, Instant processoAbertoEm, TipoVoo tipoVoo) {
        this.processoAbertoEm = processoAbertoEm;
        this.tipoVoo = tipoVoo;
        this.id = UUID.randomUUID();
        this.bagagemId = bagagemId;
        this.companhiaId = companhiaId;
        this.empresaId = empresaId;
        this.bdoId = bdoId;
        this.numeroProcesso = numeroProcesso;
        this.passageiroNome = passageiroNome;
        this.endereco = endereco;
        this.etapa = EtapaEntrega.AGUARDANDO_MOTORISTA;
        this.encaminhadoPor = encaminhadoPor;
        this.encaminhadoEm = agora;
        this.atualizadoEm = agora;
    }

    /** V68: o sistema da companhia enviou o processo pela API - sem bagagem registrada no Milebag. */
    public static EncaminhamentoEntrega daIntegracao(
            UUID companhiaId, UUID empresaId, UUID bdoId, String numeroProcesso, String passageiroNome, String endereco,
            UUID chaveId, Instant agora, Instant processoAbertoEm, TipoVoo tipoVoo) {
        EncaminhamentoEntrega encaminhamento = new EncaminhamentoEntrega(
                null, companhiaId, empresaId, bdoId, numeroProcesso, passageiroNome, endereco, chaveId, agora, processoAbertoEm, tipoVoo);
        encaminhamento.origem = OrigemEncaminhamento.INTEGRACAO;
        return encaminhamento;
    }

    /** O BDO ja foi apagado da empresa; a chave estrangeira tambem o anularia. */
    public void cancelar(UUID funcionarioId, Instant agora) {
        this.etapa = EtapaEntrega.CANCELADO;
        this.bdoId = null;
        this.canceladoPor = funcionarioId;
        this.canceladoEm = agora;
        this.atualizadoEm = agora;
    }
}
