package com.marillia.milebag.core.util;

import jakarta.servlet.http.HttpServletRequest;

/**
 * IP de quem fez a requisicao, para os limites por IP (login, pedido de demonstracao).
 *
 * <p>O Caddy (unica porta publica) sobrescreve o {@code X-Forwarded-For} recebido de fora com o IP real do visitante,
 * entao o primeiro item e confiavel atras dele. Sem proxy (desenvolvimento), vale o endereco da conexao.</p>
 */
public final class IpCliente {

    private IpCliente() {
    }

    public static String de(HttpServletRequest request) {
        String encaminhado = request.getHeader("X-Forwarded-For");
        if (encaminhado != null && !encaminhado.isBlank()) {
            return encaminhado.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
