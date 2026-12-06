package com.marillia.milebag.core.config.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class RegistroSegurancaTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(RegistroSeguranca.LOGGER);
    private final ListAppender<ILoggingEvent> eventos = new ListAppender<>();

    @BeforeEach
    void capturar() {
        eventos.start();
        logger.addAppender(eventos);
    }

    @AfterEach
    void soltar() {
        logger.detachAppender(eventos);
    }

    private List<String> mensagens() {
        return eventos.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
    }

    @Test
    void mascaraOLoginSemExporOResto() {
        assertThat(RegistroSeguranca.mascarar("joao.silva@empresa.com")).isEqualTo("jo***");
        assertThat(RegistroSeguranca.mascarar("ab")).isEqualTo("***");
        assertThat(RegistroSeguranca.mascarar(null)).isEqualTo("-");
    }

    @Test
    void loginRecusadoRegistraLoginMascaradoEIpSemASenha() {
        RegistroSeguranca.loginRecusado("joao.silva@empresa.com", "203.0.113.7");

        assertThat(eventos.list).singleElement().extracting(ILoggingEvent::getLevel).isEqualTo(Level.WARN);
        assertThat(mensagens().get(0)).contains("login-recusado", "jo***", "203.0.113.7").doesNotContain("silva");
    }

    @Test
    void loginAceitoRegistraContaEmpresaEPapel() {
        UUID usuario = UUID.randomUUID();
        UUID empresa = UUID.randomUUID();

        RegistroSeguranca.loginAceito(usuario, empresa, "MOTORISTA", "203.0.113.7");

        assertThat(mensagens().get(0)).contains("login-aceito", usuario.toString(), empresa.toString(), "MOTORISTA");
    }

    @Test
    void bloqueioRegistraOTipoEOAlvoMascaradoQuandoForLogin() {
        RegistroSeguranca.bloqueioIniciado("login", "joao.silva@empresa.com");
        RegistroSeguranca.bloqueioIniciado("ip", "203.0.113.7");

        assertThat(mensagens().get(0)).contains("bloqueio-login", "jo***").doesNotContain("silva");
        assertThat(mensagens().get(1)).contains("bloqueio-ip", "203.0.113.7");
    }

    @Test
    void acessoNegadoRegistraQuemTentouEOQue() {
        AuthenticatedUser usuario = new AuthenticatedUser(UUID.randomUUID(), UUID.randomUUID(), "MOTORISTA");

        RegistroSeguranca.acessoNegado(usuario, "GET", "/api/v1/gestao/entregas", "203.0.113.7");

        assertThat(eventos.list.get(0).getLevel()).isEqualTo(Level.WARN);
        assertThat(mensagens().get(0)).contains("acesso-negado", usuario.userId().toString(), usuario.tenantId().toString(),
                "MOTORISTA", "GET /api/v1/gestao/entregas", "203.0.113.7");
    }

    @Test
    void sessaoInvalidaEAcessoSemUsuarioNaoQuebram() {
        RegistroSeguranca.sessaoInvalida("GET", "/api/v1/gestao/entregas", "203.0.113.7");
        RegistroSeguranca.acessoNegado(null, "GET", "/api/v1/plano", null);

        assertThat(mensagens()).hasSize(2);
        assertThat(mensagens().get(0)).contains("sessao-invalida", "GET /api/v1/gestao/entregas");
        assertThat(mensagens().get(1)).contains("acesso-negado", "usuario=-");
    }
}
