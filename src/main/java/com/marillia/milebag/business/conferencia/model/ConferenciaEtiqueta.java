package com.marillia.milebag.business.conferencia.model;

import java.time.Instant;
import java.util.UUID;

import com.marillia.milebag.core.base.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Conferencia da etiqueta de uma mala na retirada ou na entrega (HU40, V69). Nunca e editada. */
@Entity
@Table(name = "conferencia_etiqueta")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ConferenciaEtiqueta extends BaseEntity {

    @Column(name = "entrega_id", nullable = false, updatable = false)
    private UUID entregaId;

    @Column(name = "bdo_id", nullable = false, updatable = false)
    private UUID bdoId;

    @Column(name = "motorista_id", nullable = false, updatable = false)
    private UUID motoristaId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private MomentoConferencia momento;

    @Column(name = "retirada_id", updatable = false)
    private UUID retiradaId;

    @Column(name = "comprovante_id", updatable = false)
    private UUID comprovanteId;

    @Column(name = "numero_esperado", updatable = false, length = 50)
    private String numeroEsperado;

    @Column(name = "numero_lido", updatable = false, length = 20)
    private String numeroLido;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private OrigemConferencia origem;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 15)
    private ResultadoConferencia resultado;

    @Enumerated(EnumType.STRING)
    @Column(updatable = false, length = 30)
    private MotivoConferencia motivo;

    @Column(updatable = false, length = 200)
    private String complemento;

    @Column(name = "data_hora", nullable = false, updatable = false)
    private Instant dataHora;

    /** {@code etapaId}: a retirada ou o comprovante, conforme o momento. */
    public ConferenciaEtiqueta(
            UUID entregaId, UUID bdoId, UUID motoristaId, MomentoConferencia momento, UUID etapaId, Avaliacao avaliacao, Instant dataHora) {
        this.entregaId = entregaId;
        this.bdoId = bdoId;
        this.motoristaId = motoristaId;
        this.momento = momento;
        this.retiradaId = momento == MomentoConferencia.RETIRADA ? etapaId : null;
        this.comprovanteId = momento == MomentoConferencia.ENTREGA ? etapaId : null;
        this.numeroEsperado = avaliacao.esperado();
        this.numeroLido = avaliacao.lido();
        this.origem = avaliacao.origem();
        this.resultado = avaliacao.resultado();
        this.motivo = avaliacao.motivo();
        this.complemento = avaliacao.complemento();
        this.dataHora = dataHora;
    }

    /** O que a comparacao concluiu sobre uma mala. */
    public record Avaliacao(
            String esperado, String lido, OrigemConferencia origem, ResultadoConferencia resultado, MotivoConferencia motivo,
            String complemento) {
    }

    /** Texto para o historico e para o aviso da empresa. */
    public String descricao() {
        StringBuilder texto = new StringBuilder("Esperada: ").append(numeroEsperado == null ? "não informada" : numeroEsperado)
                .append(". Lida: ").append(numeroLido == null ? "nenhuma" : numeroLido);
        if (origem == OrigemConferencia.CODIGO_BARRAS) {
            texto.append(" (código de barras)");
        } else if (origem == OrigemConferencia.DIGITADO) {
            texto.append(" (digitada)");
        }
        texto.append('.');
        if (motivo != null) {
            texto.append(" Motivo: ").append(motivo.texto());
            if (complemento != null) {
                texto.append(" (").append(complemento).append(')');
            }
            texto.append('.');
        }
        return texto.toString();
    }
}
