package com.marillia.milebag.core.util;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * IP de quem fez a requisicao, para os limites por IP (login, pedido de demonstracao).
 *
 * <p>O {@code X-Forwarded-For} so e aceito quando a conexao vem de um endereco privado ou local - o Caddy, que e a
 * unica porta publica e sobrescreve o cabecalho recebido da internet. Se a API ficar exposta direto, quem chega de
 * um IP publico nao consegue forjar o proprio IP pelo cabecalho (auditoria de seguranca, 2026-12).</p>
 */
public final class IpCliente {

    private IpCliente() {
    }

    public static String de(HttpServletRequest request) {
        String conexao = request.getRemoteAddr();
        String encaminhado = request.getHeader("X-Forwarded-For");
        if (encaminhado != null && !encaminhado.isBlank() && enderecoDeProxy(conexao)) {
            return encaminhado.split(",")[0].trim();
        }
        return conexao;
    }

    /** Loopback, rede privada (10/8, 172.16/12, 192.168/16, fc00::/7) ou link-local. */
    static boolean enderecoDeProxy(String ip) {
        if (ip == null || ip.isBlank() || !ip.matches("[0-9a-fA-F:.%]+")) {
            return false;
        }
        try {
            // So literais de IP chegam aqui (regex acima): getByName nao faz consulta de DNS.
            InetAddress endereco = InetAddress.getByName(ip);
            if (endereco.isLoopbackAddress() || endereco.isSiteLocalAddress() || endereco.isLinkLocalAddress()) {
                return true;
            }
            return endereco instanceof Inet6Address && (endereco.getAddress()[0] & 0xfe) == 0xfc;
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
