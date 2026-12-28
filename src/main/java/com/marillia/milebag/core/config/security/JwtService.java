package com.marillia.milebag.core.config.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import com.nimbusds.jose.jwk.source.ImmutableSecret;

/**
 * Emissao e validacao do JWT usado para autenticar requisicoes e propagar a
 * identidade do tenant (claim {@code tenantId}) - decisao de isolamento
 * multi-tenant documentada em {@code research.md} da feature 001, secao 3.
 *
 * <p>Este servico so cobre validacao/emissao do token em si. O fluxo de
 * login (verificacao de usuario/senha, HU22) fica em {@code AutenticacaoService}.</p>
 */
@Service
public class JwtService {

    private static final String CLAIM_TENANT_ID = "tenantId";
    private static final String CLAIM_PAPEL = "papel";

    /** Tamanho minimo do segredo, em bytes, para cada algoritmo (RFC 7518, secao 3.2). */
    private static final int BYTES_HS256 = 32;
    private static final int BYTES_HS384 = 48;
    private static final int BYTES_HS512 = 64;

    private final JwtProperties properties;
    private final MacAlgorithm algoritmo;
    private final JwtEncoder emissor;
    private final JwtDecoder validador;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        byte[] segredo = properties.secret().getBytes(StandardCharsets.UTF_8);
        this.algoritmo = algoritmoPara(segredo.length);
        SecretKey chave = new SecretKeySpec(segredo, "HmacSHA" + algoritmo.getName().substring("HS".length()));
        this.emissor = new NimbusJwtEncoder(new ImmutableSecret<>(chave));
        this.validador = criarValidador(chave, algoritmo);
    }

    /** O mais forte que o segredo permite: a mesma regra do JJWT, para as sessoes ja abertas continuarem valendo. */
    private static MacAlgorithm algoritmoPara(int bytesDoSegredo) {
        if (bytesDoSegredo < BYTES_HS256) {
            throw new IllegalStateException("MILEBAG_JWT_SECRET precisa ter pelo menos " + BYTES_HS256 + " bytes.");
        }
        if (bytesDoSegredo >= BYTES_HS512) {
            return MacAlgorithm.HS512;
        }
        return bytesDoSegredo >= BYTES_HS384 ? MacAlgorithm.HS384 : MacAlgorithm.HS256;
    }

    /** Sem a folga de 60 s que o Spring Security da por padrao: o token deixa de valer na hora marcada. */
    private static JwtDecoder criarValidador(SecretKey chave, MacAlgorithm algoritmo) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(chave).macAlgorithm(algoritmo).build();
        decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        return decoder;
    }

    /**
     * {@code tenantId} nulo (HU14): token do administrador da plataforma,
     * que nao e escopado a nenhum tenant - a claim simplesmente nao e
     * incluida, em vez de gravar um UUID sentinela.
     */
    public String gerarToken(UUID userId, UUID tenantId, String papel) {
        Instant agora = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .subject(userId.toString())
                .claim(CLAIM_PAPEL, papel)
                .issuedAt(agora)
                .expiresAt(agora.plus(properties.expirationMinutes(), ChronoUnit.MINUTES));
        if (tenantId != null) {
            claims.claim(CLAIM_TENANT_ID, tenantId.toString());
        }
        JwsHeader cabecalho = JwsHeader.with(algoritmo).build();
        return emissor.encode(JwtEncoderParameters.from(cabecalho, claims.build())).getTokenValue();
    }

    /**
     * @throws JwtException se o token estiver ausente, expirado, com
     *                       assinatura invalida ou sem as claims esperadas.
     */
    public AuthenticatedUser validarToken(String token) {
        Jwt jwt = validador.decode(token);
        String tenantId = jwt.getClaimAsString(CLAIM_TENANT_ID);
        return new AuthenticatedUser(
                UUID.fromString(jwt.getSubject()),
                tenantId != null ? UUID.fromString(tenantId) : null,
                jwt.getClaimAsString(CLAIM_PAPEL),
                jwt.getIssuedAt());
    }
}
