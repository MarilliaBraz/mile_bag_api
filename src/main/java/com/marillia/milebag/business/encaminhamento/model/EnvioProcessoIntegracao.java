package com.marillia.milebag.business.encaminhamento.model;

import java.time.Instant;
import java.util.UUID;

/**
 * V68: processo enviado pelo sistema da companhia. Com {@code telex} (o texto do BDO do WorldTracer), os campos vazios
 * sao lidos dele; os informados valem sobre os lidos.
 */
public record EnvioProcessoIntegracao(
        UUID empresaId, String numeroProcesso, String passageiroNome, String endereco, String telefone, String email,
        String etiqueta, Instant processoAbertoEm, String tipoVoo, String telex) {
}
