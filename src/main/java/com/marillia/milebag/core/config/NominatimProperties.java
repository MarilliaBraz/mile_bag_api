package com.marillia.milebag.core.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Servico de geocodificacao open source escolhido como default (Nominatim) -
 * ver research.md da feature 001, secao 5. {@code userAgent} identifica a
 * aplicacao nas requisicoes, exigido pela politica de uso do Nominatim
 * publico (https://operations.osmfoundation.org/policies/nominatim/).
 * {@code intervaloMinimo} espaca as consultas: a mesma politica permite no
 * maximo uma por segundo, e a busca do endereco de entrega pode fazer ate
 * tres seguidas (texto do BDO, endereco do CEP e texto limpo).
 */
@ConfigurationProperties(prefix = "milebag.rotas.nominatim")
public record NominatimProperties(String baseUrl, String userAgent, Duration intervaloMinimo) {

    public NominatimProperties {
        if (intervaloMinimo == null) {
            intervaloMinimo = Duration.ofSeconds(1);
        }
    }
}
