package com.marillia.milebag.business.conferencia.model;

import java.util.List;

/**
 * As conferencias que chegam com a retirada ou com o comprovante. {@code daFilaOffline}: a etapa ja aconteceu, entao um
 * dado faltando nunca a recusa. Vazia: versao do app anterior a HU40.
 */
public record ConferenciasDaEtapa(List<ConferenciaInformada> malas, boolean daFilaOffline) {

    public static final ConferenciasDaEtapa NENHUMA = new ConferenciasDaEtapa(List.of(), false);

    public ConferenciasDaEtapa {
        malas = malas == null ? List.of() : List.copyOf(malas);
    }
}
