package com.marillia.milebag.core.geo;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Cliente HTTP dos servicos de mapa de terceiros (Nominatim, BrasilAPI), com tempo-limite: sem ele, um servico lento
 * prendia a requisicao do motorista indefinidamente - e a busca do endereco pode fazer ate tres consultas seguidas.
 */
final class ClienteHttpMapa {

    static final Duration TEMPO_CONEXAO = Duration.ofSeconds(3);
    static final Duration TEMPO_RESPOSTA = Duration.ofSeconds(5);

    private ClienteHttpMapa() {
    }

    static RestClient.Builder comTempoLimite(String baseUrl) {
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(TEMPO_CONEXAO).build());
        fabrica.setReadTimeout(TEMPO_RESPOSTA);
        return RestClient.builder().baseUrl(baseUrl).requestFactory(fabrica);
    }
}
