package com.marillia.milebag.business.encaminhamento.model;

import java.time.Instant;
import java.util.UUID;

/**
 * V68: o que o sistema da companhia ve de um processo enviado pela API. {@code codigoWorldTracer} traduz a etapa para os
 * codigos de status de entrega do WorldTracer: OF (saiu para entrega), OD (entregue) e UN (nao entregue); nulo antes
 * da saida e no cancelamento.
 */
public record ProcessoIntegracao(
        UUID id, UUID companhiaId, String numeroProcesso, UUID empresaId, String empresaNome, EtapaEntrega etapa,
        String codigoWorldTracer, Instant encaminhadoEm, Instant coletadoEm, Instant entregueEm, Instant naoEntregueEm,
        Instant canceladoEm) {

    public static String codigoWorldTracer(EtapaEntrega etapa) {
        return switch (etapa) {
            case A_CAMINHO -> "OF";
            case ENTREGUE -> "OD";
            case NAO_ENTREGUE -> "UN";
            case AGUARDANDO_MOTORISTA, MOTORISTA_DESIGNADO, CANCELADO -> null;
        };
    }
}
