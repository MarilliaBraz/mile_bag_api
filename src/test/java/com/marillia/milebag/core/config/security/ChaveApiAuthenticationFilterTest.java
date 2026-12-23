package com.marillia.milebag.core.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

class ChaveApiAuthenticationFilterTest {

    private final UUID companhia = UUID.randomUUID();
    private final AtomicReference<String> chaveRecebida = new AtomicReference<>();
    private final ChaveApiAuthenticationFilter filtro = new ChaveApiAuthenticationFilter((chave, ip) -> {
        chaveRecebida.set(chave);
        return "mbk_boa".equals(chave)
                ? new AutenticadorChaveApi.Autenticada(new AuthenticatedUser(UUID.randomUUID(), companhia, Papeis.INTEGRACAO_COMPANHIA))
                : new AutenticadorChaveApi.Invalida();
    });

    @AfterEach
    void limpar() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void semChaveNaIntegracaoResponde401MesmoComJwt() throws Exception {
        var requisicao = new MockHttpServletRequest("GET", "/api/integracao/v1/processos/X");
        requisicao.addHeader("Authorization", "Bearer qualquer");
        var resposta = new MockHttpServletResponse();
        var cadeia = new MockFilterChain();

        filtro.doFilter(requisicao, resposta, cadeia);

        assertThat(resposta.getStatus()).isEqualTo(401);
        assertThat(cadeia.getRequest()).isNull();
    }

    @Test
    void chaveValidaAutenticaComOPapelDeIntegracaoELimpaOTenant() throws Exception {
        var requisicao = new MockHttpServletRequest("GET", "/api/integracao/v1/empresas-entrega");
        requisicao.addHeader("X-Api-Key", "mbk_boa");
        AtomicReference<UUID> tenantNaChamada = new AtomicReference<>();
        var cadeia = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
                tenantNaChamada.set(TenantContext.get());
            }
        };

        filtro.doFilter(requisicao, new MockHttpServletResponse(), cadeia);

        assertThat(tenantNaChamada.get()).isEqualTo(companhia);
        assertThat(TenantContext.get()).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .anyMatch(a -> a.getAuthority().equals("ROLE_" + Papeis.INTEGRACAO_COMPANHIA));
    }

    @Test
    void chaveEmOutraRotaEIgnorada() throws Exception {
        var requisicao = new MockHttpServletRequest("GET", "/api/v1/companhia/integracao/chaves");
        requisicao.addHeader("X-Api-Key", "mbk_boa");
        var cadeia = new MockFilterChain();

        filtro.doFilter(requisicao, new MockHttpServletResponse(), cadeia);

        assertThat(chaveRecebida.get()).isNull();
        assertThat(cadeia.getRequest()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void caminhoCodificadoTambemPassaPeloFiltro() throws Exception {
        var requisicao = new MockHttpServletRequest("GET", "/api/%69ntegracao/v1/processos/X");
        var resposta = new MockHttpServletResponse();

        filtro.doFilter(requisicao, resposta, new MockFilterChain());

        assertThat(resposta.getStatus()).isEqualTo(401);
    }
}
