package com.marillia.milebag.business.entrega.bagagemcarona;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.marillia.milebag.business.entrega.service.EntregaService;
import com.marillia.milebag.core.config.security.AuthenticatedUser;

/** Endpoints de vinculo de bagagem carona (HU05) - ver contracts/bagagem-carona-api.md. */
@RestController
@RequestMapping("/api/v1/entregas/{entregaId}/bagagens-carona")
public class BagagemCaronaController {

    private final BagagemCaronaService bagagemCaronaService;
    private final EntregaService entregaService;

    public BagagemCaronaController(BagagemCaronaService bagagemCaronaService, EntregaService entregaService) {
        this.entregaService = entregaService;
        this.bagagemCaronaService = bagagemCaronaService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BagagemCaronaResponse vincular(@PathVariable UUID entregaId, @RequestBody VincularBagagemCaronaRequest request,
            @AuthenticationPrincipal AuthenticatedUser usuario) {
        entregaService.exigirAcesso(entregaId, usuario);
        return BagagemCaronaResponse.de(bagagemCaronaService.vincular(entregaId, request.bdoId()));
    }

    @DeleteMapping("/{bagagemCaronaId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desvincular(@PathVariable UUID entregaId, @PathVariable UUID bagagemCaronaId, @AuthenticationPrincipal AuthenticatedUser usuario) {
        entregaService.exigirAcesso(entregaId, usuario);
        bagagemCaronaService.desvincular(entregaId, bagagemCaronaId);
    }

    @GetMapping
    public List<BagagemCaronaResponse> listar(@PathVariable UUID entregaId, @AuthenticationPrincipal AuthenticatedUser usuario) {
        entregaService.exigirAcesso(entregaId, usuario);
        return bagagemCaronaService.listarPorEntrega(entregaId).stream().map(BagagemCaronaResponse::de).toList();
    }
}
