package com.marillia.milebag.business.conferencia.model;

import java.util.UUID;

/**
 * A conferencia de uma mala como o app a envia (HU40). {@code caronaId} nulo: mala do BDO da entrega. O resultado nao
 * vem do app: a API compara de novo.
 */
public record ConferenciaInformada(
        UUID caronaId,
        String numeroEsperado,
        String numeroLido,
        OrigemConferencia origem,
        boolean companhiaConfirmada,
        MotivoConferencia motivo,
        String complemento) {
}
