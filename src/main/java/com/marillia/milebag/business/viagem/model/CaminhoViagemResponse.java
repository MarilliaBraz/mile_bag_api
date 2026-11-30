package com.marillia.milebag.business.viagem.model;

import java.time.Instant;
import java.util.List;

/**
 * Frente B1: o caminho ja percorrido na viagem atual da entrega, em ordem de horario, para desenhar no mapa.
 * {@code emAndamento}: a viagem ainda nao foi encerrada (o app segue atualizando o desenho).
 */
public record CaminhoViagemResponse(boolean emAndamento, List<Ponto> pontos) {

    public static final CaminhoViagemResponse VAZIO = new CaminhoViagemResponse(false, List.of());

    public record Ponto(double latitude, double longitude, Instant dataHora) {
    }
}
