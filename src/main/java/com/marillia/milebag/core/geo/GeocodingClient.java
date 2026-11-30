package com.marillia.milebag.core.geo;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.marillia.milebag.core.config.NominatimProperties;

/**
 * Resolve um endereco em coordenadas, via Nominatim (API {@code /search},
 * ver research.md da feature 001, secao 5). Cliente de infraestrutura puro
 * (sem regra de negocio) - por isso vive em {@code core}, nao em {@code
 * business.rota}, reaproveitado tambem por business.entrega.bagagemcarona.
 * Falha de geocodificacao (endereco nao encontrado, ou servico
 * indisponivel) e reportada como {@link Optional#empty()} - quem decide se
 * isso vira um erro e cada chamador (ex.: {@code RotaService}, FR-006).
 */
@Component
public class GeocodingClient {

    private static final Logger log = LoggerFactory.getLogger(GeocodingClient.class);

    /** O Milebag entrega no Brasil: sem o filtro, "Rua 20, Goiania" podia cair numa rua homonima de outro pais. */
    private static final String PAIS = "br";

    private final RestClient restClient;
    private final NominatimProperties properties;
    private final ConsultaCepClient consultaCep;
    private final long intervaloMinimoNanos;
    /** Fila justa: cada consulta reserva a sua vez e espera fora da trava, sem segurar quem vem depois. */
    private final ReentrantLock fila = new ReentrantLock(true);
    private long proximaVagaNanos;

    @Autowired
    public GeocodingClient(NominatimProperties properties, ConsultaCepClient consultaCep) {
        this(ClienteHttpMapa.comTempoLimite(properties.baseUrl()), properties, consultaCep, properties.intervaloMinimo());
    }

    GeocodingClient(RestClient.Builder builder, NominatimProperties properties, ConsultaCepClient consultaCep, Duration intervaloMinimo) {
        this.properties = properties;
        this.restClient = builder.build();
        this.consultaCep = consultaCep;
        this.intervaloMinimoNanos = intervaloMinimo.toNanos();
        this.proximaVagaNanos = System.nanoTime();
    }

    /**
     * Coordenada do endereco de entrega, em ate tres etapas, parando na primeira que o mapa achar: o texto como esta no
     * BDO; o endereco oficial do CEP, se o CEP for da mesma cidade; e o texto sem quadra, lote, casa e condominio. O
     * padrao goiano ("rua 20 qd k lt 25 vila morais") so era achado na segunda ou na terceira.
     */
    public Optional<Coordenada> geocodificar(String endereco) {
        if (endereco == null || endereco.isBlank()) {
            return Optional.empty();
        }
        EnderecoParaBusca partes = EnderecoParaBusca.de(endereco);
        Optional<Coordenada> encontrada = buscar(endereco);
        if (encontrada.isEmpty()) {
            encontrada = partes.cep()
                    .flatMap(consultaCep::consultar)
                    .filter(oficial -> oficial.rua() != null && !oficial.rua().isBlank() && partes.mesmaCidade(oficial.cidade()))
                    .flatMap(oficial -> buscar(textoDoCep(oficial)));
        }
        String limpo = partes.textoLimpo();
        if (encontrada.isEmpty() && !limpo.isBlank() && !limpo.equalsIgnoreCase(endereco.strip())) {
            encontrada = buscar(limpo);
        }
        if (encontrada.isEmpty()) {
            // Sem o endereco no log (dado pessoal do passageiro, LGPD).
            log.warn("Endereco de entrega nao encontrado no mapa em nenhuma etapa (cep informado: {}).", partes.cep().isPresent());
        }
        return encontrada;
    }

    private static String textoDoCep(ConsultaCepClient.EnderecoCep oficial) {
        return Stream.of(oficial.rua(), oficial.bairro(), oficial.cidade(), oficial.uf())
                .filter(parte -> parte != null && !parte.isBlank())
                .collect(Collectors.joining(", "));
    }

    private Optional<Coordenada> buscar(String consulta) {
        if (!aguardarVez()) {
            return Optional.empty();
        }
        try {
            List<ResultadoNominatim> resultados = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/search")
                            .queryParam("q", consulta)
                            .queryParam("format", "json")
                            .queryParam("countrycodes", PAIS)
                            .queryParam("limit", 1)
                            .build())
                    .header(HttpHeaders.USER_AGENT, properties.userAgent())
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<ResultadoNominatim>>() {
                    });

            if (resultados == null || resultados.isEmpty()) {
                return Optional.empty();
            }

            ResultadoNominatim resultado = resultados.get(0);
            return Optional.of(new Coordenada(Double.parseDouble(resultado.lat()), Double.parseDouble(resultado.lon())));
        } catch (RestClientException | NumberFormatException e) {
            // So o tipo do erro: a mensagem traria a URL com o endereco do passageiro (LGPD).
            log.warn("Falha ao geocodificar endereco via Nominatim ({}).", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /**
     * Intervalo minimo entre consultas, para todo o sistema (politica do Nominatim): reserva a proxima vaga sob a trava
     * e espera fora dela. Interrompida, desiste sem consultar - consultar furaria o intervalo.
     */
    private boolean aguardarVez() {
        long minhaVez;
        fila.lock();
        try {
            minhaVez = Math.max(System.nanoTime(), proximaVagaNanos);
            proximaVagaNanos = minhaVez + intervaloMinimoNanos;
        } finally {
            fila.unlock();
        }
        long espera = minhaVez - System.nanoTime();
        if (espera <= 0) {
            return true;
        }
        try {
            Thread.sleep(Duration.ofNanos(espera));
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * V52: a cidade do endereco, pelo mesmo servico (com {@code addressdetails}) - para o BDO antigo que nao traz a
     * cidade separada. Vazio se o servico nao achar; {@link ServicoMapaIndisponivelException} se ele estiver fora ou
     * recusar (limite de uso) - quem chama nao pode tratar a falha como "outra cidade".
     */
    public Optional<String> cidadeDe(String endereco) {
        if (!aguardarVez()) {
            throw new ServicoMapaIndisponivelException(new InterruptedException("Consulta ao mapa interrompida."));
        }
        try {
            List<ResultadoComEndereco> resultados = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/search")
                            .queryParam("q", endereco)
                            .queryParam("format", "json")
                            .queryParam("addressdetails", 1)
                            .queryParam("countrycodes", PAIS)
                            .queryParam("limit", 1)
                            .build())
                    .header(HttpHeaders.USER_AGENT, properties.userAgent())
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<ResultadoComEndereco>>() {
                    });
            if (resultados == null || resultados.isEmpty() || resultados.get(0).address() == null) {
                return Optional.empty();
            }
            Map<String, String> partes = resultados.get(0).address();
            for (String chave : List.of("city", "town", "municipality", "village")) {
                String cidade = partes.get(chave);
                if (cidade != null && !cidade.isBlank()) {
                    return Optional.of(cidade);
                }
            }
            return Optional.empty();
        } catch (RestClientException e) {
            log.warn("Falha ao descobrir a cidade do endereco via Nominatim ({}).", e.getClass().getSimpleName());
            throw new ServicoMapaIndisponivelException(e);
        }
    }

    /**
     * A cidade de uma coordenada, como "Cidade/UF" (API {@code /reverse}) - para mostrar onde fica uma praca de
     * pedagio. Vazio se o servico nao achar ou estiver fora: e so informativo, nunca impede gravar a localizacao.
     */
    public Optional<String> cidadeEm(double latitude, double longitude) {
        if (!aguardarVez()) {
            return Optional.empty();
        }
        try {
            ResultadoComEndereco resultado = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/reverse")
                            .queryParam("lat", latitude)
                            .queryParam("lon", longitude)
                            .queryParam("format", "json")
                            .queryParam("addressdetails", 1)
                            .queryParam("zoom", 10)
                            .build())
                    .header(HttpHeaders.USER_AGENT, properties.userAgent())
                    .retrieve()
                    .body(ResultadoComEndereco.class);
            return resultado == null ? Optional.empty() : cidadeComUf(resultado.address());
        } catch (RestClientException e) {
            log.warn("Falha ao descobrir a cidade da coordenada {}, {} via Nominatim.", latitude, longitude, e);
            return Optional.empty();
        }
    }

    /** "Cidade/UF" a partir do endereco do Nominatim; so a cidade se nao vier a UF (codigo ISO "BR-SP"). */
    static Optional<String> cidadeComUf(Map<String, String> partes) {
        if (partes == null) {
            return Optional.empty();
        }
        Optional<String> cidade = List.of("city", "town", "municipality", "village").stream()
                .map(partes::get)
                .filter(valor -> valor != null && !valor.isBlank())
                .findFirst();
        String iso = partes.get("ISO3166-2-lvl4");
        String uf = iso != null && iso.startsWith("BR-") ? iso.substring(3) : null;
        return cidade.map(nome -> uf == null ? nome : nome + "/" + uf);
    }

    private record ResultadoNominatim(String lat, String lon) {
    }

    private record ResultadoComEndereco(Map<String, String> address) {
    }
}
