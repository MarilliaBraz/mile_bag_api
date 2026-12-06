package com.marillia.milebag.business.tenant.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

import com.marillia.milebag.core.config.security.RegistroSeguranca;
import com.marillia.milebag.core.exception.LoginBloqueadoException;

/**
 * Bloqueio temporario apos varias senhas erradas (HU22), por login e por IP.
 *
 * <p>Por login: protege a senha de uma conta. Por IP (auditoria de seguranca, 2026-12): impede que um mesmo endereco
 * teste uma senha comum em muitas contas ("password spraying"), o que o limite por login sozinho nao pega. Falhas
 * antigas deixam de contar depois de {@link #BLOQUEIO}, e o mapa e limpo quando cresce demais (logins inventados nao
 * enchem a memoria).</p>
 *
 * <p>Em memoria: vale para uma unica instancia da API; com varias instancias o contador deveria ir para um
 * armazenamento compartilhado.</p>
 */
@Component
public class LimitadorTentativasLogin {

    static final int MAXIMO_FALHAS = 5;
    static final int MAXIMO_FALHAS_POR_IP = 20;
    static final Duration BLOQUEIO = Duration.ofMinutes(15);
    static final int LIMITE_ENTRADAS = 10_000;

    private record Estado(int falhas, Instant ultimaFalha, Instant bloqueadoAte) {

        boolean bloqueadoEm(Instant agora) {
            return bloqueadoAte != null && agora.isBefore(bloqueadoAte);
        }

        /** Sem bloqueio em vigor e sem falha nos ultimos {@link #BLOQUEIO}: pode ser esquecido. */
        boolean expiradoEm(Instant agora) {
            return !bloqueadoEm(agora) && !agora.isBefore(ultimaFalha.plus(BLOQUEIO));
        }
    }

    private final Map<String, Estado> porLogin = new ConcurrentHashMap<>();
    private final Map<String, Estado> porIp = new ConcurrentHashMap<>();
    private final Clock relogio;

    public LimitadorTentativasLogin() {
        this(Clock.systemUTC());
    }

    LimitadorTentativasLogin(Clock relogio) {
        this.relogio = relogio;
    }

    /** @throws LoginBloqueadoException se o login ainda estiver bloqueado. */
    public void verificar(String login) {
        verificar(porLogin, chave(login));
    }

    /** @throws LoginBloqueadoException se o IP ainda estiver bloqueado. IP nulo (sem requisicao HTTP) nao e limitado. */
    public void verificarIp(String ip) {
        if (ip != null) {
            verificar(porIp, ip);
        }
    }

    public void registrarFalha(String login) {
        if (registrar(porLogin, chave(login), MAXIMO_FALHAS)) {
            RegistroSeguranca.bloqueioIniciado("login", login);
        }
    }

    public void registrarFalhaIp(String ip) {
        if (ip != null) {
            if (registrar(porIp, ip, MAXIMO_FALHAS_POR_IP)) {
                RegistroSeguranca.bloqueioIniciado("ip", ip);
            }
        }
    }

    /** Zera so o contador do login: um acerto no meio nao pode liberar o IP para continuar testando outras contas. */
    public void registrarSucesso(String login) {
        porLogin.remove(chave(login));
    }

    private void verificar(Map<String, Estado> mapa, String chave) {
        Instant agora = relogio.instant();
        Estado estado = mapa.get(chave);
        if (estado == null) {
            return;
        }
        if (estado.bloqueadoEm(agora)) {
            long minutos = Math.max(1, Duration.between(agora, estado.bloqueadoAte()).toMinutes() + 1);
            throw new LoginBloqueadoException(minutos);
        }
        if (estado.expiradoEm(agora)) {
            mapa.remove(chave, estado);
        }
    }

    /** @return se esta falha foi a que comecou o bloqueio (para o registro de seguranca sair uma vez, nao a cada tentativa). */
    private boolean registrar(Map<String, Estado> mapa, String chave, int maximo) {
        Instant agora = relogio.instant();
        if (mapa.size() >= LIMITE_ENTRADAS) {
            mapa.entrySet().removeIf(entrada -> entrada.getValue().expiradoEm(agora));
        }
        Estado novo = mapa.compute(chave, (k, atual) -> {
            int falhas = atual == null || atual.expiradoEm(agora) ? 1 : atual.falhas() + 1;
            return new Estado(falhas, agora, falhas >= maximo ? agora.plus(BLOQUEIO) : null);
        });
        return novo.falhas() == maximo;
    }

    private String chave(String login) {
        return login == null ? "" : login.trim().toLowerCase(Locale.ROOT);
    }
}
