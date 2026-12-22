package com.marillia.milebag.business.integracao.service;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;

import com.marillia.milebag.core.exception.RegraNegocioException;

/**
 * V68: regras do endereco do aviso automatico. So HTTPS, sem usuario/senha na URL, e nunca para a rede interna do
 * servidor (localhost, IPs privados, link-local, metadados de nuvem): sem isso, quem cadastra o endereco poderia usar a
 * API para chamar servicos internos (SSRF). O IP e conferido no cadastro e de novo antes de cada envio, porque o DNS
 * pode mudar depois.
 */
final class EnderecoAviso {

    static final int TAMANHO_MAXIMO = 500;

    /** Resolve nomes; trocado nos testes. */
    interface Resolvedor {
        InetAddress[] resolver(String host) throws UnknownHostException;
    }

    static final Resolvedor DNS = InetAddress::getAllByName;

    private EnderecoAviso() {
    }

    /** @return a URL normalizada, pronta para gravar. */
    static String validar(String url, Resolvedor resolvedor) {
        if (url == null || url.isBlank() || url.strip().length() > TAMANHO_MAXIMO) {
            throw new RegraNegocioException("Informe o endereco HTTPS que recebe os avisos (ate " + TAMANHO_MAXIMO + " caracteres).");
        }
        URI uri;
        try {
            uri = new URI(url.strip());
        } catch (URISyntaxException e) {
            throw new RegraNegocioException("Endereco invalido.");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null) {
            throw new RegraNegocioException("Use um endereco https:// completo, sem usuario, senha ou #.");
        }
        if (uri.getPort() != -1 && uri.getPort() != 443) {
            throw new RegraNegocioException("Use a porta padrao do HTTPS (443).");
        }
        conferirDestino(uri.getHost(), resolvedor);
        return uri.toString();
    }

    /** @throws RegraNegocioException se o nome nao resolve ou algum IP dele e da rede interna. */
    static void conferirDestino(String host, Resolvedor resolvedor) {
        String nome = host.toLowerCase(Locale.ROOT);
        if (nome.equals("localhost") || nome.endsWith(".localhost") || nome.endsWith(".local") || nome.endsWith(".internal")) {
            throw new RegraNegocioException("O endereco do aviso nao pode apontar para a rede interna.");
        }
        InetAddress[] enderecos;
        try {
            enderecos = resolvedor.resolver(host);
        } catch (UnknownHostException e) {
            throw new RegraNegocioException("Nao foi possivel encontrar o servidor " + host + ".");
        }
        for (InetAddress endereco : enderecos) {
            if (interno(endereco)) {
                throw new RegraNegocioException("O endereco do aviso nao pode apontar para a rede interna.");
            }
        }
    }

    static boolean interno(InetAddress endereco) {
        if (endereco.isAnyLocalAddress() || endereco.isLoopbackAddress() || endereco.isLinkLocalAddress()
                || endereco.isSiteLocalAddress() || endereco.isMulticastAddress()) {
            return true;
        }
        byte[] b = endereco.getAddress();
        if (endereco instanceof Inet6Address) {
            // fc00::/7 (rede privada do IPv6) e IPv4 embutido (::ffff:a.b.c.d) com destino interno.
            if ((b[0] & 0xfe) == 0xfc) {
                return true;
            }
            boolean ipv4Mapeado = true;
            for (int i = 0; i < 10; i++) {
                ipv4Mapeado &= b[i] == 0;
            }
            if (ipv4Mapeado && (b[10] & 0xff) == 0xff && (b[11] & 0xff) == 0xff) {
                try {
                    return interno(InetAddress.getByAddress(new byte[] {b[12], b[13], b[14], b[15]}));
                } catch (UnknownHostException e) {
                    return true;
                }
            }
            return false;
        }
        int primeiro = b[0] & 0xff;
        int segundo = b[1] & 0xff;
        // 0.0.0.0/8, 100.64.0.0/10 (CGNAT) e 198.18.0.0/15 (testes) ficam de fora das verificacoes do Java.
        return primeiro == 0 || (primeiro == 100 && segundo >= 64 && segundo <= 127) || (primeiro == 198 && (segundo == 18 || segundo == 19));
    }
}
