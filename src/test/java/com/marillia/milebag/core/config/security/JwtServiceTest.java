package com.marillia.milebag.core.config.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

/** Emissao e validacao do token de sessao, incluindo os tokens emitidos pela biblioteca anterior (JJWT). */
class JwtServiceTest {

    private static final String TEXTO_SEGREDO = "segredo-ficticio-so-de-teste-".repeat(3);
    private static final UUID USUARIO = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID EMPRESA = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final long UMA_HORA = 60;

    /** Corpo dos tokens abaixo: emitidos pelo JJWT 0.12.6 com o segredo ficticio deste teste (vencem em 2126). */
    private static final String CORPO_JJWT = "eyJzdWIiOiIxMTExMTExMS0xMTExLTExMTEtMTExMS0xMTExMTExMTExMTEiLCJwYXBlbCI6Ik1PVE9SSVNUQSIs"
            + "ImlhdCI6MTc5ODQ1NTE1MSwiZXhwIjo0OTUyMDU1MTUxLCJ0ZW5hbnRJZCI6IjIyMjIyMjIyLTIyMjItMjIyMi0yMjIyLTIyMjIyMjIyMjIyMiJ9";

    @ParameterizedTest
    @CsvSource({
        "32, eyJhbGciOiJIUzI1NiJ9, QOrdigEbsVjJucxzosEYtlY5t1Do2KLd6iEuqgwfC4Y",
        "48, eyJhbGciOiJIUzM4NCJ9, fGNofHGaPBbXFUwXUjnsbS-mR41rdbHqaysT-UGNJTmBe10c35MUzXnHwrk76ewL",
        "64, eyJhbGciOiJIUzUxMiJ9, g3tLNGNjq7XsBNGwp9IHZpgTebWkqFdqA0VdQ9AwFUPt2ahhvKeRss-0AO-ASAhcovzgfod5W0PiKN5pyR23nA"
    })
    void aceitaSessaoAbertaAntesDaTrocaDaBiblioteca(int tamanhoSegredo, String cabecalho, String assinatura) {
        AuthenticatedUser usuario = servico(tamanhoSegredo, UMA_HORA).validarToken(cabecalho + "." + CORPO_JJWT + "." + assinatura);

        assertThat(usuario).isEqualTo(new AuthenticatedUser(USUARIO, EMPRESA, "MOTORISTA", Instant.ofEpochSecond(1_798_455_151L)));
    }

    @ParameterizedTest
    @CsvSource({"32, HS256", "47, HS256", "48, HS384", "63, HS384", "64, HS512"})
    void assinaComOAlgoritmoDoTamanhoDoSegredo(int tamanhoSegredo, String algoritmo) {
        String token = servico(tamanhoSegredo, UMA_HORA).gerarToken(USUARIO, EMPRESA, "MOTORISTA");

        assertThat(new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]))).contains("\"" + algoritmo + "\"");
    }

    @Test
    void devolveAIdentidadeGravadaNoToken() {
        JwtService servico = servico(64, UMA_HORA);

        AuthenticatedUser usuario = servico.validarToken(servico.gerarToken(USUARIO, EMPRESA, "ADMINISTRADOR_TENANT"));

        assertThat(usuario.userId()).isEqualTo(USUARIO);
        assertThat(usuario.tenantId()).isEqualTo(EMPRESA);
        assertThat(usuario.papel()).isEqualTo("ADMINISTRADOR_TENANT");
        assertThat(usuario.emitidoEm()).isNotNull();
    }

    @Test
    void administradorDaPlataformaNaoTemEmpresa() {
        JwtService servico = servico(64, UMA_HORA);

        assertThat(servico.validarToken(servico.gerarToken(USUARIO, null, "ADMINISTRADOR_PLATAFORMA")).tenantId()).isNull();
    }

    @Test
    void recusaTokenVencidoSemFolga() {
        Instant agora = Instant.now();
        var chave = new SecretKeySpec(TEXTO_SEGREDO.substring(0, 64).getBytes(StandardCharsets.UTF_8), "HmacSHA512");
        var claims = JwtClaimsSet.builder().subject(USUARIO.toString()).issuedAt(agora.minusSeconds(60)).expiresAt(agora.minusSeconds(2)).build();
        String vencido = new NimbusJwtEncoder(new ImmutableSecret<>(chave))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS512).build(), claims)).getTokenValue();

        assertThatThrownBy(() -> servico(64, UMA_HORA).validarToken(vencido)).isInstanceOf(JwtException.class).hasMessageContaining("expired");
    }

    @Test
    void recusaAssinaturaDeOutroSegredo() {
        String deOutro = new JwtService(new JwtProperties("x".repeat(64), UMA_HORA)).gerarToken(USUARIO, EMPRESA, "MOTORISTA");

        assertThatThrownBy(() -> servico(64, UMA_HORA).validarToken(deOutro)).isInstanceOf(JwtException.class);
    }

    @Test
    void recusaTokenSemAssinatura() {
        String semAssinatura = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes()) + "." + CORPO_JJWT + ".";

        assertThatThrownBy(() -> servico(64, UMA_HORA).validarToken(semAssinatura)).isInstanceOf(JwtException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "a.b.c"})
    void recusaTextoQueNaoEToken(String token) {
        assertThatThrownBy(() -> servico(64, UMA_HORA).validarToken(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void naoLigaComSegredoCurto() {
        assertThatThrownBy(() -> servico(31, UMA_HORA)).isInstanceOf(IllegalStateException.class).hasMessageContaining("MILEBAG_JWT_SECRET");
    }

    private static JwtService servico(int tamanhoSegredo, long minutos) {
        return new JwtService(new JwtProperties(TEXTO_SEGREDO.substring(0, tamanhoSegredo), minutos));
    }
}
