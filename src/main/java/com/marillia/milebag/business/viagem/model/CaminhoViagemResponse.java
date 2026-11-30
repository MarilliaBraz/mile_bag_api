package com.marillia.milebag.business.viagem.model;

import java.time.Instant;
import java.util.List;

import com.marillia.milebag.core.geo.Coordenada;

/**
 * Frente B1: o caminho ja percorrido na viagem atual da entrega, em ordem de horario, para desenhar no mapa.
 * {@code emAndamento}: a viagem ainda nao foi encerrada (o app segue atualizando o desenho). {@code destino}: o
 * endereco de entrega no mapa (frente C2, mapa da empresa) - nulo se a rota nao chegou a ser calculada.
 */
public record CaminhoViagemResponse(boolean emAndamento, List<Ponto> pontos, Coordenada destino) {

    public static final CaminhoViagemResponse VAZIO = new CaminhoViagemResponse(false, List.of(), null);

    public record Ponto(double latitude, double longitude, Instant dataHora) {
    }
}
