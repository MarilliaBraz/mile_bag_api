package com.marillia.milebag.business.integracao.service;

import org.springframework.beans.factory.annotation.Autowired;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.marillia.milebag.business.integracao.model.WebhookCompanhia;
import com.marillia.milebag.business.integracao.repository.WebhookCompanhiaRepository;
import com.marillia.milebag.core.exception.ConflitoException;
import com.marillia.milebag.core.exception.RecursoNaoEncontradoException;

/** V68: o endereco do aviso automatico da companhia e o segredo que assina os avisos. */
@Service
public class WebhookCompanhiaService {

    private static final Logger log = LoggerFactory.getLogger(WebhookCompanhiaService.class);
    static final String INICIO_SEGREDO = "mbs_";

    /** {@code segredo} so vem preenchido quando acabou de ser criado ou trocado; depois a tela mostra so o fim. */
    public record WebhookResumo(String url, String segredo, String finalSegredo, Instant atualizadoEm) {
    }

    private final WebhookCompanhiaRepository repository;
    private final SecureRandom aleatorio = new SecureRandom();
    private final EnderecoAviso.Resolvedor resolvedor;

    @Autowired
    public WebhookCompanhiaService(WebhookCompanhiaRepository repository) {
        this(repository, EnderecoAviso.DNS);
    }

    WebhookCompanhiaService(WebhookCompanhiaRepository repository, EnderecoAviso.Resolvedor resolvedor) {
        this.repository = repository;
        this.resolvedor = resolvedor;
    }

    @Transactional(readOnly = true)
    public Optional<WebhookResumo> consultar(UUID companhiaId) {
        return repository.findById(companhiaId).map(w -> resumo(w, false));
    }

    /** Primeiro cadastro cria o segredo e o devolve uma vez; trocar so o endereco mantem o segredo. */
    @Transactional
    public WebhookResumo definir(UUID companhiaId, String url, UUID usuarioId) {
        String valida = EnderecoAviso.validar(url, resolvedor);
        Instant agora = Instant.now();
        Optional<WebhookCompanhia> atual = repository.findById(companhiaId);
        if (atual.isPresent()) {
            atual.get().trocarUrl(valida, usuarioId, agora);
            log.info("Endereco do aviso da companhia {} trocado.", companhiaId);
            return resumo(repository.save(atual.get()), false);
        }
        WebhookCompanhia novo;
        try {
            novo = repository.saveAndFlush(new WebhookCompanhia(companhiaId, valida, segredoNovo(), usuarioId, agora));
        } catch (DataIntegrityViolationException e) {
            throw new ConflitoException("O endereco do aviso acabou de ser cadastrado em outra tela: atualize e tente de novo.");
        }
        log.info("Endereco do aviso da companhia {} cadastrado.", companhiaId);
        return resumo(novo, true);
    }

    @Transactional
    public WebhookResumo trocarSegredo(UUID companhiaId, UUID usuarioId) {
        WebhookCompanhia webhook = repository.findById(companhiaId)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Cadastre o endereco do aviso primeiro."));
        webhook.trocarSegredo(segredoNovo(), usuarioId, Instant.now());
        log.info("Segredo do aviso da companhia {} trocado.", companhiaId);
        return resumo(repository.save(webhook), true);
    }

    @Transactional
    public void remover(UUID companhiaId) {
        repository.deleteById(companhiaId);
        log.info("Endereco do aviso da companhia {} removido.", companhiaId);
    }

    @Transactional(readOnly = true)
    public Optional<WebhookCompanhia> daCompanhia(UUID companhiaId) {
        return repository.findById(companhiaId);
    }

    private String segredoNovo() {
        byte[] bytes = new byte[32];
        aleatorio.nextBytes(bytes);
        return INICIO_SEGREDO + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static WebhookResumo resumo(WebhookCompanhia webhook, boolean mostrarSegredo) {
        String segredo = webhook.getSegredo();
        return new WebhookResumo(webhook.getUrl(), mostrarSegredo ? segredo : null, segredo.substring(segredo.length() - 4),
                webhook.getAtualizadoEm());
    }
}
