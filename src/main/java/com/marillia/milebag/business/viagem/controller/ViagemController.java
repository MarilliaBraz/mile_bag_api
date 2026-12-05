package com.marillia.milebag.business.viagem.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.marillia.milebag.business.entrega.service.EntregaService;
import com.marillia.milebag.business.viagem.model.CaminhoViagemResponse;
import com.marillia.milebag.business.viagem.model.CheckpointResponse;
import com.marillia.milebag.business.viagem.model.EncerrarTrajetoRequest;
import com.marillia.milebag.business.viagem.model.IniciarViagemRequest;
import com.marillia.milebag.business.viagem.model.RegistrarCheckpointRequest;
import com.marillia.milebag.business.viagem.model.TrajetoDetalhadoResponse;
import com.marillia.milebag.business.viagem.model.TrajetoIniciadoResponse;
import com.marillia.milebag.business.viagem.service.CaminhoViagemService;
import com.marillia.milebag.business.viagem.service.ViagemService;
import com.marillia.milebag.core.config.security.AuthenticatedUser;

/** Endpoints do trajeto da viagem (HU04) - ver contracts/viagem-api.md. */
@RestController
@RequestMapping("/api/v1/entregas/{entregaId}/viagem")
public class ViagemController {

    private final ViagemService viagemService;
    private final CaminhoViagemService caminhoViagemService;
    private final EntregaService entregaService;

    public ViagemController(ViagemService viagemService, CaminhoViagemService caminhoViagemService, EntregaService entregaService) {
        this.entregaService = entregaService;
        this.viagemService = viagemService;
        this.caminhoViagemService = caminhoViagemService;
    }

    @PostMapping("/iniciar")
    @ResponseStatus(HttpStatus.CREATED)
    public TrajetoIniciadoResponse iniciar(@PathVariable UUID entregaId, @RequestBody(required = false) IniciarViagemRequest request,
            @AuthenticationPrincipal AuthenticatedUser usuario) {
        entregaService.exigirAcesso(entregaId, usuario);
        return viagemService.iniciarViagem(entregaId, request);
    }

    @GetMapping
    public TrajetoDetalhadoResponse consultar(@PathVariable UUID entregaId, @AuthenticationPrincipal AuthenticatedUser usuario) {
        entregaService.exigirAcesso(entregaId, usuario);
        return viagemService.consultar(entregaId);
    }

    /** Frente B1: caminho ja percorrido na viagem, para o mapa (so o motorista da viagem e a empresa). */
    @GetMapping("/caminho")
    public CaminhoViagemResponse caminho(@PathVariable UUID entregaId, @AuthenticationPrincipal AuthenticatedUser usuario) {
        return caminhoViagemService.caminho(entregaId, usuario);
    }

    @PostMapping("/checkpoints")
    @ResponseStatus(HttpStatus.CREATED)
    public CheckpointResponse registrarCheckpoint(@PathVariable UUID entregaId, @RequestBody RegistrarCheckpointRequest request,
            @AuthenticationPrincipal AuthenticatedUser usuario) {
        entregaService.exigirAcesso(entregaId, usuario);
        return viagemService.registrarCheckpoint(entregaId, request);
    }

    @PostMapping("/encerrar")
    public TrajetoDetalhadoResponse encerrar(@PathVariable UUID entregaId, @RequestBody(required = false) EncerrarTrajetoRequest request,
            @AuthenticationPrincipal AuthenticatedUser usuario) {
        entregaService.exigirAcesso(entregaId, usuario);
        return viagemService.encerrarTrajeto(entregaId, request);
    }
}
