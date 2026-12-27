package com.marillia.milebag.business.sincronizacao.model;

import java.util.List;
import java.util.UUID;

import com.marillia.milebag.business.conferencia.model.ConferenciaInformada;

/** Adaptacao de {@code POST /retirada} (multipart, V48) para o lote offline: fotos em base64. */
public record PayloadRetiradaRegistrada(
        UUID entregaId,
        String fotoBase64,
        String nomeArquivo,
        List<FotoOffline> avarias,
        String observacaoAvaria,
        String dataHora,
        Double latitude,
        Double longitude,
        // HU40: ausente nos eventos de versoes anteriores do app.
        List<ConferenciaInformada> conferencias) {
}
