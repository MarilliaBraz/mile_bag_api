package com.marillia.milebag.business.bagagemencontrada.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Descricao da bagagem sem etiqueta (HU35): tipo, tamanho, cor e aeroporto obrigatorios; o peso (kg) e opcional. Os valores chegam como texto
 * para que um valor fora das opcoes vire 400 com mensagem clara.
 */
public record DescreverBagagemRequest(
        String tipoVolume, String tamanho, String cor, List<String> sinais, String marca, String observacoes, BigDecimal pesoKg,
        String aeroportoCodigo) {
}
