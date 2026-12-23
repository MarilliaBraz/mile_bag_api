package com.marillia.milebag.business.integracao.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.marillia.milebag.business.encaminhamento.model.EtapaEntrega;
import com.marillia.milebag.business.encaminhamento.model.ProcessoIntegracao;
import com.marillia.milebag.business.integracao.model.WebhookCompanhia;
import com.marillia.milebag.core.exception.RegraNegocioException;

/** Endereco do aviso (sem rede interna), assinatura HMAC do aviso e espera entre tentativas. */
class AvisoIntegracaoTest {

    private static final EnderecoAviso.Resolvedor PUBLICO = host -> new InetAddress[] {InetAddress.getByName("203.0.113.5")};
    private static final EnderecoAviso.Resolvedor INTERNO = host -> new InetAddress[] {InetAddress.getByName("10.0.0.5")};

    @Test
    void aceitaSoHttpsPublicoSemCredenciais() {
        assertThat(EnderecoAviso.validar(" https://sistema.exemplo.com/avisos ", PUBLICO)).isEqualTo("https://sistema.exemplo.com/avisos");
        assertThatThrownBy(() -> EnderecoAviso.validar("http://sistema.exemplo.com", PUBLICO)).isInstanceOf(RegraNegocioException.class);
        assertThatThrownBy(() -> EnderecoAviso.validar("https://user:pw@sistema.exemplo.com", PUBLICO)).isInstanceOf(RegraNegocioException.class);
        assertThatThrownBy(() -> EnderecoAviso.validar("https://sistema.exemplo.com:8443/x", PUBLICO)).isInstanceOf(RegraNegocioException.class);
    }

    @Test
    void recusaEnderecosDaRedeInterna() throws Exception {
        assertThatThrownBy(() -> EnderecoAviso.validar("https://sistema.exemplo.com", INTERNO)).isInstanceOf(RegraNegocioException.class);
        assertThatThrownBy(() -> EnderecoAviso.validar("https://localhost/x", PUBLICO)).isInstanceOf(RegraNegocioException.class);
        for (String ip : new String[] {"127.0.0.1", "169.254.169.254", "192.168.1.1", "172.16.0.1", "100.64.0.1", "0.0.0.0", "::1",
                "fd00::1", "::ffff:10.0.0.1", "2002:a00:1::", "64:ff9b::a9fe:a9fe", "64:ff9b:1::a9fe:a9fe", "::10.0.0.1", "2001:0:4136::1", "fe80::1"}) {
            assertThat(EnderecoAviso.interno(InetAddress.getByName(ip))).as(ip).isTrue();
        }
        assertThat(EnderecoAviso.interno(InetAddress.getByName("8.8.8.8"))).isFalse();
        assertThat(EnderecoAviso.interno(InetAddress.getByName("2606:4700::1111"))).isFalse();
    }

    @Test
    void enviaOAvisoAssinadoComOSegredoDaCompanhia() {
        AtomicReference<HttpRequest> enviada = new AtomicReference<>();
        ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
        EnviadorAvisoIntegracao enviador = new EnviadorAvisoIntegracao(json, requisicao -> {
            enviada.set(requisicao);
            return 204;
        }, PUBLICO);
        WebhookCompanhia webhook = new WebhookCompanhia(UUID.randomUUID(), "https://sistema.exemplo.com/avisos", "mbs_segredo", UUID.randomUUID(),
                Instant.now());

        assertThat(enviador.enviar(webhook, processo())).isTrue();

        String assinatura = enviada.get().headers().firstValue("X-Milebag-Assinatura").orElseThrow();
        assertThat(assinatura).matches("t=\\d+,v1=[0-9a-f]{64}");
        assertThat(enviada.get().headers().firstValue("X-Milebag-Evento")).contains(EnviadorAvisoIntegracao.EVENTO);
        assertThat(EnviadorAvisoIntegracao.assinar("mbs_segredo", "1.{}")).isEqualTo(EnviadorAvisoIntegracao.assinar("mbs_segredo", "1.{}"))
                .isNotEqualTo(EnviadorAvisoIntegracao.assinar("outro", "1.{}"));
    }

    @Test
    void respostaDeErroOuDestinoInternoContaComoFalha() {
        ObjectMapper json = new ObjectMapper().registerModule(new JavaTimeModule());
        WebhookCompanhia webhook = new WebhookCompanhia(UUID.randomUUID(), "https://sistema.exemplo.com/avisos", "mbs_segredo", UUID.randomUUID(),
                Instant.now());

        assertThat(new EnviadorAvisoIntegracao(json, r -> 500, PUBLICO).enviar(webhook, processo())).isFalse();
        assertThat(new EnviadorAvisoIntegracao(json, r -> 200, INTERNO).enviar(webhook, processo())).isFalse();
    }

    @Test
    void esperaCresceAteSeisHoras() {
        assertThat(AgendadorAvisosIntegracao.espera(1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(AgendadorAvisosIntegracao.espera(4)).isEqualTo(Duration.ofMinutes(8));
        assertThat(AgendadorAvisosIntegracao.espera(10)).isEqualTo(Duration.ofHours(6));
    }

    private static ProcessoIntegracao processo() {
        return new ProcessoIntegracao(UUID.randomUUID(), UUID.randomUUID(), "GYNZZ12345", UUID.randomUUID(), "Entregas Rapidas",
                EtapaEntrega.A_CAMINHO, "OF", Instant.now(), Instant.now(), null, null, null);
    }
}
