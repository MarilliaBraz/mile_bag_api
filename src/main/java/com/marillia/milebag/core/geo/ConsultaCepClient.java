package com.marillia.milebag.core.geo;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.marillia.milebag.core.config.ConsultaCepProperties;
import com.marillia.milebag.core.config.NominatimProperties;

/**
 * Endereco oficial de um CEP (BrasilAPI, que reune Correios e outras bases). Serve de segunda tentativa quando o mapa
 * nao acha o endereco escrito no BDO: a rua e o bairro dos Correios o Nominatim conhece. CEP inexistente ou servico
 * fora do ar voltam vazios - a busca segue para a proxima etapa.
 */
@Component
public class ConsultaCepClient {

    private static final Logger log = LoggerFactory.getLogger(ConsultaCepClient.class);

    /** Rua, bairro, cidade e UF do CEP; rua e bairro podem faltar (CEP geral de cidade pequena). */
    public record EnderecoCep(String rua, String bairro, String cidade, String uf) {
    }

    private final RestClient restClient;
    private final String userAgent;

    public ConsultaCepClient(ConsultaCepProperties properties, NominatimProperties nominatim) {
        this.restClient = ClienteHttpMapa.comTempoLimite(properties.baseUrl()).build();
        this.userAgent = nominatim.userAgent();
    }

    public Optional<EnderecoCep> consultar(String cep) {
        if (cep == null || !cep.matches("\\d{8}")) {
            return Optional.empty();
        }
        try {
            RespostaBrasilApi resposta = restClient.get()
                    .uri("/api/cep/v1/{cep}", cep)
                    .header(HttpHeaders.USER_AGENT, userAgent)
                    .retrieve()
                    .body(RespostaBrasilApi.class);
            if (resposta == null || resposta.city() == null) {
                return Optional.empty();
            }
            return Optional.of(new EnderecoCep(resposta.street(), resposta.neighborhood(), resposta.city(), resposta.state()));
        } catch (RestClientException e) {
            log.warn("CEP nao consultado na BrasilAPI ({}) - a busca do endereco segue sem ele.", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    private record RespostaBrasilApi(String street, String neighborhood, String city, String state) {
    }
}
