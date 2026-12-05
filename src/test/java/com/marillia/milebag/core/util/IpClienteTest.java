package com.marillia.milebag.core.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/** Auditoria de seguranca (2026-12): o X-Forwarded-For so vale vindo do proxy (endereco privado). */
class IpClienteTest {

    private static MockHttpServletRequest requisicao(String conexao, String encaminhado) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(conexao);
        if (encaminhado != null) {
            request.addHeader("X-Forwarded-For", encaminhado);
        }
        return request;
    }

    @Test
    void atrasDoProxyUsaOPrimeiroIpDoCabecalho() {
        assertThat(IpCliente.de(requisicao("172.18.0.5", "203.0.113.7, 172.18.0.2"))).isEqualTo("203.0.113.7");
        assertThat(IpCliente.de(requisicao("127.0.0.1", "203.0.113.7"))).isEqualTo("203.0.113.7");
        assertThat(IpCliente.de(requisicao("fd00::1", "203.0.113.7"))).isEqualTo("203.0.113.7");
    }

    @Test
    void conexaoDiretaDeIpPublicoIgnoraOCabecalhoForjado() {
        assertThat(IpCliente.de(requisicao("198.51.100.9", "10.0.0.1"))).isEqualTo("198.51.100.9");
        assertThat(IpCliente.de(requisicao("2001:db8::1", "203.0.113.7"))).isEqualTo("2001:db8::1");
    }

    @Test
    void semCabecalhoUsaAConexao() {
        assertThat(IpCliente.de(requisicao("172.18.0.5", null))).isEqualTo("172.18.0.5");
    }

    @Test
    void nomeEmVezDeIpNaoEProxy() {
        assertThat(IpCliente.enderecoDeProxy("localhost")).isFalse();
        assertThat(IpCliente.enderecoDeProxy("")).isFalse();
        assertThat(IpCliente.enderecoDeProxy(null)).isFalse();
    }
}
