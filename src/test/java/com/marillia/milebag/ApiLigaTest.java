package com.marillia.milebag;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Liga a API inteira, com PostgreSQL real e todas as migracoes, e faz um login por HTTP. Os outros testes montam so as
 * pecas que exercitam: passavam mesmo quando uma troca de versao impedia a aplicacao de iniciar.
 */
@Testcontainers
@ActiveProfiles("dev")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ApiLigaTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

    @TempDir
    static Path armazenamento;

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    @Value("${local.server.port}")
    private int porta;

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry propriedades) {
        propriedades.add("spring.datasource.url", postgres::getJdbcUrl);
        propriedades.add("spring.datasource.username", postgres::getUsername);
        propriedades.add("spring.datasource.password", postgres::getPassword);
        propriedades.add("spring.flyway.user", postgres::getUsername);
        propriedades.add("spring.flyway.password", postgres::getPassword);
        propriedades.add("spring.jpa.show-sql", () -> "false");
        propriedades.add("logging.level.org.hibernate.SQL", () -> "WARN");
        propriedades.add("milebag.armazenamento.diretorio-base", armazenamento::toString);
    }

    @Test
    void entraEConsultaComOTokenRecebido() throws Exception {
        HttpResponse<String> login = enviar(requisicao("/api/v1/auth/login").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"login\":\"empresa\",\"senha\":\"12345678\"}")));
        assertThat(login.statusCode()).isEqualTo(200);
        String token = json.readTree(login.body()).path("token").asText();

        HttpResponse<String> aeroportos = enviar(requisicao("/api/v1/aeroportos").header("Authorization", "Bearer " + token));
        assertThat(aeroportos.statusCode()).isEqualTo(200);
        assertThat(json.readTree(aeroportos.body()).get(0).path("codigo").asText()).hasSize(3);
    }

    @Test
    void recusaQuemNaoTemTokenValido() throws Exception {
        HttpResponse<String> resposta = enviar(requisicao("/api/v1/aeroportos").header("Authorization", "Bearer a.b.c"));

        assertThat(resposta.statusCode()).isEqualTo(401);
        assertThat(resposta.headers().firstValue("Content-Type")).hasValueSatisfying(tipo -> assertThat(tipo).startsWith("application/problem+json"));
    }

    @Test
    void publicaADocumentacaoDaApi() throws Exception {
        HttpResponse<String> resposta = enviar(requisicao("/api-docs"));

        assertThat(resposta.statusCode()).isEqualTo(200);
        assertThat(json.readTree(resposta.body()).path("paths").has("/api/v1/auth/login")).isTrue();
    }

    private HttpRequest.Builder requisicao(String caminho) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + porta + caminho));
    }

    private HttpResponse<String> enviar(HttpRequest.Builder requisicao) throws Exception {
        return http.send(requisicao.build(), HttpResponse.BodyHandlers.ofString());
    }
}
