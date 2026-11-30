package com.marillia.milebag.core.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Duration;
import java.util.Optional;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.marillia.milebag.core.config.NominatimProperties;

/**
 * Busca do endereco de entrega em etapas: o texto do BDO, o endereco oficial do CEP (se for da mesma cidade) e o texto
 * limpo de quadra e lote. Antes so havia a primeira, e 6 de 10 BDOs reais de Goiania ficavam sem destino e sem rota.
 */
class GeocodingClientBuscaTest {

    private static final String ACHOU = "[{\"lat\":\"-16.6786\",\"lon\":\"-49.2538\"}]";
    private static final String NADA = "[]";

    private MockRestServiceServer nominatim;
    private ConsultaCepClient consultaCep;
    private GeocodingClient cliente;

    @BeforeEach
    void preparar() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://nominatim.teste");
        nominatim = MockRestServiceServer.bindTo(builder).build();
        consultaCep = mock(ConsultaCepClient.class);
        cliente = new GeocodingClient(builder, new NominatimProperties("https://nominatim.teste", "milebag-teste", null),
                consultaCep, Duration.ZERO);
    }

    @Test
    void enderecoQueOMapaAchaDeCaraNaoConsultaOCep() {
        nominatim.expect(requestTo(Matchers.containsString("q=Av.%20Goi%C3%A1s")))
                .andExpect(queryParam("countrycodes", "br"))
                .andRespond(withSuccess(ACHOU, MediaType.APPLICATION_JSON));

        assertThat(cliente.geocodificar("Av. Goiás, 100, Goiânia - GO, 74000-100"))
                .contains(new Coordenada(-16.6786, -49.2538));
        verify(consultaCep, never()).consultar(anyString());
        nominatim.verify();
    }

    @Test
    void comQuadraELoteUsaOEnderecoOficialDoCep() {
        when(consultaCep.consultar("74620230"))
                .thenReturn(Optional.of(new ConsultaCepClient.EnderecoCep("Rua 20", "Vila Morais", "Goiânia", "GO")));
        nominatim.expect(requestTo(Matchers.containsString("qd%20k"))).andRespond(withSuccess(NADA, MediaType.APPLICATION_JSON));
        nominatim.expect(requestTo(Matchers.containsString("q=Rua%2020,%20Vila%20Morais,%20Goi%C3%A2nia,%20GO")))
                .andRespond(withSuccess(ACHOU, MediaType.APPLICATION_JSON));

        assertThat(cliente.geocodificar("rua 20 qd k lt 25 vila morais, Goiânia - GO, 74620-230")).isPresent();
        nominatim.verify();
    }

    @Test
    void cepDeOutraCidadeEIgnoradoEValeOTextoLimpo() {
        // 72980-250 e de Pirenopolis: o endereco do CEP levaria o motorista para outra cidade.
        when(consultaCep.consultar("72980250"))
                .thenReturn(Optional.of(new ConsultaCepClient.EnderecoCep("Rua do Bonfim", "Centro Histórico", "Pirenópolis", "GO")));
        nominatim.expect(requestTo(Matchers.containsString("N447"))).andRespond(withSuccess(NADA, MediaType.APPLICATION_JSON));
        nominatim.expect(requestTo(Matchers.containsString("q=Rua%201%20Jardim%20Esmeralda,%20GOIANIA,%20GO")))
                .andRespond(withSuccess(ACHOU, MediaType.APPLICATION_JSON));

        assertThat(cliente.geocodificar("RUA 1 N447 JD ESMERALDA, GOIANIA - GO, 72980-250")).isPresent();
        nominatim.verify();
    }

    @Test
    void semCepTentaOTextoLimpoDepoisDoOriginal() {
        nominatim.expect(requestTo(Matchers.containsString("Quadra%2010"))).andRespond(withSuccess(NADA, MediaType.APPLICATION_JSON));
        nominatim.expect(requestTo(Matchers.containsString("q=Avenida%20T-63%20Setor%20Bueno,%20Goi%C3%A2nia,%20GO")))
                .andRespond(withSuccess(ACHOU, MediaType.APPLICATION_JSON));

        assertThat(cliente.geocodificar("Av. T-63 Quadra 10 Lote 5 St Bueno, Goiânia - GO")).isPresent();
        nominatim.verify();
    }

    @Test
    void nadaEncontradoEmNenhumaEtapaFicaVazio() {
        when(consultaCep.consultar(anyString())).thenReturn(Optional.empty());
        nominatim.expect(requestTo(Matchers.containsString("XOSALOMK,%2052"))).andRespond(withSuccess(NADA, MediaType.APPLICATION_JSON));
        nominatim.expect(requestTo(Matchers.containsString("Xosalomk"))).andRespond(withSuccess(NADA, MediaType.APPLICATION_JSON));

        assertThat(cliente.geocodificar("Rua Carona XOSALOMK, 52, Goiânia - GO, 74000-100")).isEmpty();
        nominatim.verify();
    }

    @Test
    void falhaDoMapaNaPrimeiraEtapaAindaTentaAsOutras() {
        nominatim.expect(requestTo(Matchers.containsString("Quadra%2010"))).andRespond(withServerError());
        nominatim.expect(requestTo(Matchers.containsString("Setor%20Bueno"))).andRespond(withSuccess(ACHOU, MediaType.APPLICATION_JSON));

        assertThat(cliente.geocodificar("Av. T-63 Quadra 10 Lote 5 St Bueno, Goiânia - GO")).isPresent();
        nominatim.verify();
    }
}
