package com.marillia.milebag.business.integracao.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.marillia.milebag.business.integracao.model.ChaveApiCompanhia;
import com.marillia.milebag.business.integracao.repository.ChaveApiCompanhiaRepository;
import com.marillia.milebag.business.tenant.model.Tenant;
import com.marillia.milebag.business.tenant.repository.TenantRepository;
import com.marillia.milebag.core.config.security.AuthenticatedUser;
import com.marillia.milebag.core.config.security.AutenticadorChaveApi;
import com.marillia.milebag.core.config.security.Papeis;
import com.marillia.milebag.core.exception.RecursoNaoEncontradoException;
import com.marillia.milebag.core.exception.RegraNegocioException;

/**
 * V68: chaves de API das companhias aereas. A chave tem o formato {@code mbk_<prefixo>_<segredo>}: o prefixo (8
 * caracteres) localiza a chave sem varrer a tabela e aparece na tela; a chave inteira so e mostrada uma vez, na
 * criacao, e no banco fica apenas o SHA-256 dela (como a senha, nao da para recuperar - so revogar e criar outra).
 */
@Service
public class ChaveApiService implements AutenticadorChaveApi {

    private static final Logger log = LoggerFactory.getLogger(ChaveApiService.class);
    static final String INICIO = "mbk_";
    static final int MAXIMO_CHAVES_ATIVAS = 5;
    private static final Pattern FORMATO = Pattern.compile("mbk_([a-z0-9]{8})_([A-Za-z0-9_-]{43})");
    private static final String LETRAS_PREFIXO = "abcdefghijklmnopqrstuvwxyz0123456789";
    /** O ultimo uso e gravado no maximo uma vez por minuto por chave, para nao escrever no banco a cada chamada. */
    private static final Duration INTERVALO_REGISTRO_USO = Duration.ofMinutes(1);

    /** A chave criada: {@code chave} so existe nesta resposta. */
    public record ChaveCriada(ChaveResumo resumo, String chave) {
    }

    public record ChaveResumo(UUID id, String nome, String prefixo, Instant criadaEm, Instant ultimoUsoEm, Instant revogadaEm,
            boolean ativa) {

        static ChaveResumo de(ChaveApiCompanhia chave) {
            return new ChaveResumo(chave.getId(), chave.getNome(), INICIO + chave.getPrefixo(), chave.getCriadaEm(),
                    chave.getUltimoUsoEm(), chave.getRevogadaEm(), chave.ativa());
        }
    }

    private final ChaveApiCompanhiaRepository repository;
    private final TenantRepository tenantRepository;
    private final LimitadorChamadasIntegracao limitador;
    private final SecureRandom aleatorio = new SecureRandom();

    public ChaveApiService(ChaveApiCompanhiaRepository repository, TenantRepository tenantRepository,
            LimitadorChamadasIntegracao limitador) {
        this.repository = repository;
        this.tenantRepository = tenantRepository;
        this.limitador = limitador;
    }

    @Transactional
    public ChaveCriada criar(UUID companhiaId, String nome, UUID usuarioId) {
        String nomeLimpo = nome == null ? "" : nome.strip();
        if (nomeLimpo.isEmpty() || nomeLimpo.length() > 100) {
            throw new RegraNegocioException("De um nome para a chave (ate 100 caracteres), como o sistema que vai usa-la.");
        }
        if (repository.countByCompanhiaIdAndRevogadaEmIsNull(companhiaId) >= MAXIMO_CHAVES_ATIVAS) {
            throw new RegraNegocioException("A companhia ja tem " + MAXIMO_CHAVES_ATIVAS + " chaves ativas: revogue uma antes de criar outra.");
        }
        String prefixo = prefixoNovo();
        byte[] bytes = new byte[32];
        aleatorio.nextBytes(bytes);
        String chave = INICIO + prefixo + "_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        ChaveApiCompanhia criada = repository.save(
                new ChaveApiCompanhia(companhiaId, nomeLimpo, prefixo, resumo(chave), usuarioId, Instant.now()));
        log.info("Chave de API {}{} criada para a companhia {}.", INICIO, prefixo, companhiaId);
        return new ChaveCriada(ChaveResumo.de(criada), chave);
    }

    @Transactional(readOnly = true)
    public List<ChaveResumo> listar(UUID companhiaId) {
        return repository.findByCompanhiaIdOrderByCriadaEmDesc(companhiaId).stream().map(ChaveResumo::de).toList();
    }

    @Transactional
    public ChaveResumo revogar(UUID companhiaId, UUID chaveId, UUID usuarioId) {
        ChaveApiCompanhia chave = repository.findByIdAndCompanhiaId(chaveId, companhiaId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Chave nao encontrada."));
        chave.revogar(usuarioId, Instant.now());
        log.info("Chave de API {}{} revogada.", INICIO, chave.getPrefixo());
        return ChaveResumo.de(repository.save(chave));
    }

    @Override
    public Resultado autenticar(String chave, String ip) {
        long bloqueio = limitador.ipBloqueado(ip);
        if (bloqueio > 0) {
            return new LimiteExcedido(bloqueio);
        }
        Optional<ChaveApiCompanhia> encontrada = conferir(chave);
        if (encontrada.isEmpty()) {
            limitador.registrarFalha(ip);
            return new Invalida();
        }
        ChaveApiCompanhia valida = encontrada.get();
        long espera = limitador.registrarChamada(valida.getPrefixo());
        if (espera > 0) {
            return new LimiteExcedido(espera);
        }
        registrarUso(valida);
        return new Autenticada(new AuthenticatedUser(valida.getId(), valida.getCompanhiaId(), Papeis.INTEGRACAO_COMPANHIA));
    }

    /** A chave confere, nao foi revogada e a companhia ainda existe como companhia aerea. */
    private Optional<ChaveApiCompanhia> conferir(String chave) {
        var formato = chave == null ? null : FORMATO.matcher(chave);
        if (formato == null || !formato.matches()) {
            return Optional.empty();
        }
        return repository.findByPrefixo(formato.group(1))
                .filter(ChaveApiCompanhia::ativa)
                .filter(c -> MessageDigest.isEqual(
                        c.getResumo().getBytes(StandardCharsets.US_ASCII), resumo(chave).getBytes(StandardCharsets.US_ASCII)))
                .filter(c -> tenantRepository.findById(c.getCompanhiaId()).map(Tenant::ehCompanhiaAerea).orElse(false));
    }

    private void registrarUso(ChaveApiCompanhia chave) {
        Instant agora = Instant.now();
        if (chave.getUltimoUsoEm() == null || !agora.isBefore(chave.getUltimoUsoEm().plus(INTERVALO_REGISTRO_USO))) {
            repository.registrarUso(chave.getId(), agora, agora.minus(INTERVALO_REGISTRO_USO));
        }
    }

    private String prefixoNovo() {
        for (int tentativa = 0; tentativa < 5; tentativa++) {
            StringBuilder prefixo = new StringBuilder(8);
            for (int i = 0; i < 8; i++) {
                prefixo.append(LETRAS_PREFIXO.charAt(aleatorio.nextInt(LETRAS_PREFIXO.length())));
            }
            if (repository.findByPrefixo(prefixo.toString()).isEmpty()) {
                return prefixo.toString();
            }
        }
        throw new IllegalStateException("Nao foi possivel gerar um prefixo de chave livre.");
    }

    static String resumo(String chave) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(chave.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 indisponivel.", e);
        }
    }
}
