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

    /** Resolucao do sistema com prazo: um DNS pendurado nao pode segurar o agendador. */
    static final Resolvedor DNS = host -> {
        var busca = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return InetAddress.getAllByName(host);
            } catch (UnknownHostException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
        try {
            return busca.get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            busca.cancel(true);
            throw new UnknownHostException(host);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UnknownHostException(host);
        }
    };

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

    /**
     * IPv6 por lista de permissao: so o unicast global (2000::/3), menos os prefixos de transicao que levam um IPv4
     * dentro (2002::/16 6to4, 2001:0::/32 Teredo) e o de documentacao (2001:db8::/32). Tudo o mais (::/96, ::ffff,
     * 64:ff9b::/96 e /48, fc00::/7, fe80::/10...) conta como interno.
     */
    private static boolean ipv6Publico(byte[] b) {
        int p0 = b[0] & 0xff;
        int p1 = b[1] & 0xff;
        int p2 = b[2] & 0xff;
        int p3 = b[3] & 0xff;
        if ((p0 & 0xe0) != 0x20) {
            return false;
        }
        boolean seisParaQuatro = p0 == 0x20 && p1 == 0x02;
        boolean teredo = p0 == 0x20 && p1 == 0x01 && p2 == 0x00 && p3 == 0x00;
        boolean documentacao = p0 == 0x20 && p1 == 0x01 && p2 == 0x0d && p3 == 0xb8;
        return !seisParaQuatro && !teredo && !documentacao;
    }

    static boolean interno(InetAddress endereco) {
        if (endereco.isAnyLocalAddress() || endereco.isLoopbackAddress() || endereco.isLinkLocalAddress()
                || endereco.isSiteLocalAddress() || endereco.isMulticastAddress()) {
            return true;
        }
        byte[] b = endereco.getAddress();
        if (endereco instanceof Inet6Address) {
            return !ipv6Publico(b);
        }
        int primeiro = b[0] & 0xff;
        int segundo = b[1] & 0xff;
        // 0.0.0.0/8, 100.64.0.0/10 (CGNAT) e 198.18.0.0/15 (testes) ficam de fora das verificacoes do Java.
        return primeiro == 0 || (primeiro == 100 && segundo >= 64 && segundo <= 127) || (primeiro == 198 && (segundo == 18 || segundo == 19));
    }
}
