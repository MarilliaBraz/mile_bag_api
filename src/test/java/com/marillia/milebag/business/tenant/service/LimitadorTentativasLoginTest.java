package com.marillia.milebag.business.tenant.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.marillia.milebag.core.config.security.RegistroSeguranca;
import com.marillia.milebag.core.exception.LoginBloqueadoException;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/** Auditoria de seguranca (2026-12): limite por IP, falhas que expiram e acerto que nao libera o IP. */
class LimitadorTentativasLoginTest {

    private static final String IP = "203.0.113.7";

    /** Relogio que o teste avanca a mao. */
    private static final class RelogioManual extends Clock {
        private Instant agora = Instant.parse("2026-12-05T12:00:00Z");

        void avancar(Duration duracao) {
            agora = agora.plus(duracao);
        }

        @Override
        public Instant instant() {
            return agora;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zona) {
            return this;
        }
    }

    private final RelogioManual relogio = new RelogioManual();
    private final LimitadorTentativasLogin limitador = new LimitadorTentativasLogin(relogio);

    @Test
    void ipQueErraEmMuitasContasDiferentesEBloqueado() {
        for (int i = 0; i < LimitadorTentativasLogin.MAXIMO_FALHAS_POR_IP; i++) {
            limitador.registrarFalhaIp(IP);
            limitador.registrarFalha("conta" + i + "@empresa.com");
        }

        assertThatThrownBy(() -> limitador.verificarIp(IP)).isInstanceOf(LoginBloqueadoException.class);
        assertThatCode(() -> limitador.verificarIp("198.51.100.1")).doesNotThrowAnyException();
    }

    @Test
    void bloqueioDoIpTerminaDepoisDoPrazo() {
        for (int i = 0; i < LimitadorTentativasLogin.MAXIMO_FALHAS_POR_IP; i++) {
            limitador.registrarFalhaIp(IP);
        }
        relogio.avancar(LimitadorTentativasLogin.BLOQUEIO);

        assertThatCode(() -> limitador.verificarIp(IP)).doesNotThrowAnyException();
    }

    @Test
    void falhasAntigasDeixamDeContar() {
        for (int i = 0; i < LimitadorTentativasLogin.MAXIMO_FALHAS - 1; i++) {
            limitador.registrarFalha("joao");
        }
        relogio.avancar(LimitadorTentativasLogin.BLOQUEIO.plusSeconds(1));
        limitador.registrarFalha("joao");

        assertThatCode(() -> limitador.verificar("joao")).doesNotThrowAnyException();
    }

    @Test
    void acertoZeraOLoginMasNaoOIp() {
        for (int i = 0; i < LimitadorTentativasLogin.MAXIMO_FALHAS_POR_IP - 1; i++) {
            limitador.registrarFalhaIp(IP);
        }
        limitador.registrarSucesso("conta-do-atacante");
        limitador.registrarFalhaIp(IP);

        assertThatThrownBy(() -> limitador.verificarIp(IP)).isInstanceOf(LoginBloqueadoException.class);
    }

    @Test
    void ipNuloNaoELimitado() {
        for (int i = 0; i < LimitadorTentativasLogin.MAXIMO_FALHAS_POR_IP * 2; i++) {
            limitador.registrarFalhaIp(null);
        }

        assertThatCode(() -> limitador.verificarIp(null)).doesNotThrowAnyException();
    }

    @Test
    void registraOInicioDoBloqueioUmaVezSoComOLoginMascarado() {
        Logger logger = (Logger) LoggerFactory.getLogger(RegistroSeguranca.LOGGER);
        ListAppender<ILoggingEvent> eventos = new ListAppender<>();
        eventos.start();
        logger.addAppender(eventos);
        try {
            for (int i = 0; i < LimitadorTentativasLogin.MAXIMO_FALHAS + 3; i++) {
                limitador.registrarFalha("joao.silva@empresa.com");
            }

            assertThat(eventos.list).singleElement().extracting(ILoggingEvent::getFormattedMessage)
                    .asString().contains("bloqueio-login", "jo***").doesNotContain("silva");
        } finally {
            logger.detachAppender(eventos);
        }
    }
}
