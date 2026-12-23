package com.marillia.milebag.core.config.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import com.marillia.milebag.core.util.IpCliente;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * V68: autentica o sistema da companhia aerea pela chave de API no cabecalho {@code X-Api-Key}, so nas rotas
 * {@code /api/integracao/**} - em qualquer outra rota a chave e ignorada, e nessas rotas o JWT de usuario nao vale
 * (o papel {@link Papeis#INTEGRACAO_COMPANHIA} so e aceito aqui). Chave errada ou revogada responde 401; chamadas
 * demais, 429.
 */
public class ChaveApiAuthenticationFilter extends OncePerRequestFilter {

    static final String CABECALHO = "X-Api-Key";
    static final String ROTAS = "/api/integracao/";
    private static final String TIPO_BASE = "https://milebag.com.br/erros/";
    private static final UrlPathHelper CAMINHO = new UrlPathHelper();

    private final AutenticadorChaveApi autenticador;

    public ChaveApiAuthenticationFilter(AutenticadorChaveApi autenticador) {
        this.autenticador = autenticador;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        // Caminho decodificado e normalizado, o mesmo que o Spring MVC usa: /api/%69ntegracao tambem passa por aqui.
        return !CAMINHO.getPathWithinApplication(request).startsWith(ROTAS);
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {
        String chave = request.getHeader(CABECALHO);
        if (chave == null || chave.isBlank()) {
            erro(response, HttpStatus.UNAUTHORIZED, "chave-invalida", "Informe a chave de API no cabecalho X-Api-Key.");
            return;
        }
        AutenticadorChaveApi.Resultado resultado = autenticador.autenticar(chave.strip(), IpCliente.de(request));
        if (resultado instanceof AutenticadorChaveApi.LimiteExcedido limite) {
            response.setHeader("Retry-After", String.valueOf(limite.segundosParaTentarDeNovo()));
            erro(response, HttpStatus.TOO_MANY_REQUESTS, "limite-de-chamadas", "Chamadas demais. Tente de novo em instantes.");
            return;
        }
        if (!(resultado instanceof AutenticadorChaveApi.Autenticada autenticada)) {
            RegistroSeguranca.sessaoInvalida(request);
            erro(response, HttpStatus.UNAUTHORIZED, "chave-invalida", "Chave de API invalida ou revogada.");
            return;
        }
        AuthenticatedUser usuario = autenticada.usuario();
        try {
            TenantContext.set(usuario.tenantId());
            var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + usuario.papel()));
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(usuario, null, authorities));
            filterChain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private static void erro(HttpServletResponse response, HttpStatus status, String tipo, String detalhe) throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/problem+json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        // Textos fixos, sem dado do cliente: nao precisam de escape.
        response.getWriter().write("{\"type\":\"" + TIPO_BASE + tipo + "\",\"title\":\"" + status.getReasonPhrase()
                + "\",\"status\":" + status.value() + ",\"detail\":\"" + detalhe + "\"}");
    }
}
