package com.marillia.milebag.core.config.security;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import com.marillia.milebag.core.util.IpCliente;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Eventos de seguranca no log, num logger proprio ({@value #LOGGER}) para poderem ser filtrados e, no futuro,
 * gerar alertas (auditoria de seguranca 2026-12, 2a rodada): login aceito e recusado, inicio de bloqueio por
 * excesso de erros, sessao invalida (401) e acesso negado (403).
 *
 * <p>Cada linha comeca pelo nome do evento e segue com campos {@code chave=valor}. Nunca registra senha nem token; o
 * login aparece mascarado (so os 2 primeiros caracteres), porque costuma ser o e-mail da pessoa (LGPD). A conta e
 * a empresa entram pelo id. A data e a hora vem do proprio log.</p>
 */
public final class RegistroSeguranca {

    public static final String LOGGER = "milebag.seguranca";

    private static final Logger log = LoggerFactory.getLogger(LOGGER);
    private static final String VAZIO = "-";

    private RegistroSeguranca() {
    }

    public static void loginAceito(UUID usuarioId, UUID tenantId, String papel, String ip) {
        log.info("login-aceito usuario={} tenant={} papel={} ip={}", texto(usuarioId), texto(tenantId), texto(papel), texto(ip));
    }

    public static void loginRecusado(String login, String ip) {
        log.warn("login-recusado login={} ip={}", mascarar(login), texto(ip));
    }

    /** {@code tipo}: "login" (o alvo e o login, mascarado) ou "ip". */
    public static void bloqueioIniciado(String tipo, String alvo) {
        String valor = "login".equals(tipo) ? mascarar(alvo) : texto(alvo);
        log.warn("bloqueio-{} alvo={}", tipo, valor);
    }

    public static void sessaoInvalida(String metodo, String caminho, String ip) {
        log.info("sessao-invalida rota={} {} ip={}", texto(metodo), texto(caminho), texto(ip));
    }

    /** 401 barrado pelo Spring Security (token ausente, invalido ou expirado). */
    public static void sessaoInvalida(HttpServletRequest request) {
        sessaoInvalida(request.getMethod(), request.getRequestURI(), IpCliente.de(request));
    }

    /** 403, com a conta que estiver autenticada nesta requisicao (se houver). */
    public static void acessoNegado(HttpServletRequest request) {
        acessoNegado(usuarioAutenticado(), request.getMethod(), request.getRequestURI(), IpCliente.de(request));
    }

    public static void acessoNegado(AuthenticatedUser usuario, String metodo, String caminho, String ip) {
        log.warn("acesso-negado usuario={} tenant={} papel={} rota={} {} ip={}",
                usuario == null ? VAZIO : texto(usuario.userId()), usuario == null ? VAZIO : texto(usuario.tenantId()),
                usuario == null ? VAZIO : texto(usuario.papel()), texto(metodo), texto(caminho), texto(ip));
    }

    private static AuthenticatedUser usuarioAutenticado() {
        Authentication autenticacao = SecurityContextHolder.getContext().getAuthentication();
        return autenticacao != null && autenticacao.getPrincipal() instanceof AuthenticatedUser usuario ? usuario : null;
    }

    /** Os 2 primeiros caracteres e "***"; logins de ate 2 caracteres viram so "***". */
    static String mascarar(String login) {
        if (login == null) {
            return VAZIO;
        }
        String limpo = login.trim();
        return limpo.length() <= 2 ? "***" : limpo.substring(0, 2) + "***";
    }

    private static String texto(Object valor) {
        return valor == null ? VAZIO : valor.toString();
    }
}
