package com.marillia.milebag.business.integracao.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.marillia.milebag.business.integracao.service.ChaveApiService;
import com.marillia.milebag.business.integracao.service.WebhookCompanhiaService;
import com.marillia.milebag.core.config.security.AuthenticatedUser;

/** V68: o administrador da companhia cria e revoga as chaves de API e cadastra o endereco do aviso automatico. */
@RestController
@RequestMapping("/api/v1/companhia/integracao")
public class ConfiguracaoIntegracaoController {

    public record NovaChaveRequest(String nome) {
    }

    public record WebhookRequest(String url) {
    }

    private final ChaveApiService chaves;
    private final WebhookCompanhiaService webhooks;

    public ConfiguracaoIntegracaoController(ChaveApiService chaves, WebhookCompanhiaService webhooks) {
        this.chaves = chaves;
        this.webhooks = webhooks;
    }

    @GetMapping("/chaves")
    public List<ChaveApiService.ChaveResumo> listar(@AuthenticationPrincipal AuthenticatedUser usuario) {
        return chaves.listar(usuario.tenantId());
    }

    /** A chave inteira so aparece nesta resposta. */
    @PostMapping("/chaves")
    @ResponseStatus(HttpStatus.CREATED)
    public ChaveApiService.ChaveCriada criar(@RequestBody NovaChaveRequest request, @AuthenticationPrincipal AuthenticatedUser usuario) {
        return chaves.criar(usuario.tenantId(), request == null ? null : request.nome(), usuario.userId());
    }

    @PostMapping("/chaves/{id}/revogar")
    public ChaveApiService.ChaveResumo revogar(@PathVariable UUID id, @AuthenticationPrincipal AuthenticatedUser usuario) {
        return chaves.revogar(usuario.tenantId(), id, usuario.userId());
    }

    @GetMapping("/aviso")
    public ResponseEntity<WebhookCompanhiaService.WebhookResumo> aviso(@AuthenticationPrincipal AuthenticatedUser usuario) {
        return webhooks.consultar(usuario.tenantId()).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/aviso")
    public WebhookCompanhiaService.WebhookResumo definirAviso(@RequestBody WebhookRequest request,
            @AuthenticationPrincipal AuthenticatedUser usuario) {
        return webhooks.definir(usuario.tenantId(), request == null ? null : request.url(), usuario.userId());
    }

    @PostMapping("/aviso/segredo")
    public WebhookCompanhiaService.WebhookResumo trocarSegredo(@AuthenticationPrincipal AuthenticatedUser usuario) {
        return webhooks.trocarSegredo(usuario.tenantId(), usuario.userId());
    }

    @DeleteMapping("/aviso")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removerAviso(@AuthenticationPrincipal AuthenticatedUser usuario) {
        webhooks.remover(usuario.tenantId());
    }
}
