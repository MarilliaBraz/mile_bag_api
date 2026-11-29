package com.marillia.milebag.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Servico de consulta de CEP usado como segunda tentativa na busca do endereco de entrega (ver ConsultaCepClient). */
@ConfigurationProperties(prefix = "milebag.rotas.cep")
public record ConsultaCepProperties(String baseUrl) {

    public ConsultaCepProperties {
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = "https://brasilapi.com.br";
        }
    }
}
