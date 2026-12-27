package com.marillia.milebag.business.conferencia.model;

import java.util.List;
import java.util.UUID;

/** Evento: alguma etiqueta nao conferiu (HU40). O aviso a empresa escuta depois do commit, com tudo ja carregado. */
public record EtiquetaDivergente(
        UUID entregaId,
        String bdoNumero,
        String motoristaNome,
        MomentoConferencia momento,
        List<String> malas,
        List<String> destinatarios) {
}
