package com.marillia.milebag.business.integracao.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.marillia.milebag.business.encaminhamento.model.EnvioProcessoIntegracao;
import com.marillia.milebag.business.encaminhamento.model.ProcessoIntegracao;
import com.marillia.milebag.business.encaminhamento.service.EncaminhamentoIntegracaoService;
import com.marillia.milebag.business.encaminhamento.service.ParceriaEntregaService;
import com.marillia.milebag.business.integracao.service.LimitadorChamadasIntegracao;
import com.marillia.milebag.core.config.security.AuthenticatedUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * V68: API de integracao para o sistema da companhia aerea - envia o processo (BDO) para a empresa de entrega
 * parceira e acompanha a entrega. Autenticacao pela chave de API no cabecalho {@code X-Api-Key}
 * (ChaveApiAuthenticationFilter); o usuario autenticado e a chave, e o tenant e a companhia dona dela.
 */
@RestController
@RequestMapping("/api/integracao/v1")
@Tag(name = "Integracao de companhias aereas", description = "Envio de processos (BDO) e acompanhamento da entrega pelo sistema da companhia.")
@SecurityScheme(name = "chaveApi", type = SecuritySchemeType.APIKEY, in = SecuritySchemeIn.HEADER, paramName = "X-Api-Key")
@SecurityRequirement(name = "chaveApi")
public class IntegracaoCompanhiaController {

    private final EncaminhamentoIntegracaoService service;
    private final ParceriaEntregaService parceriaService;
    private final LimitadorChamadasIntegracao limitador;

    public IntegracaoCompanhiaController(EncaminhamentoIntegracaoService service, ParceriaEntregaService parceriaService,
            LimitadorChamadasIntegracao limitador) {
        this.service = service;
        this.parceriaService = parceriaService;
        this.limitador = limitador;
    }

    @GetMapping("/empresas-entrega")
    @Operation(summary = "Empresas de entrega parceiras da companhia (o id vai em empresaId ao enviar um processo)")
    public List<ParceriaEntregaService.EmpresaEntrega> parceiras(@AuthenticationPrincipal AuthenticatedUser chave) {
        return parceriaService.parceirasDa(chave.tenantId());
    }

    @PostMapping("/processos")
    @Operation(summary = "Envia um processo para a empresa de entrega",
            description = "Campos avulsos ou o texto do BDO (telex do WorldTracer) em 'telex'. Responde 201 ao criar e 200 se o "
                    + "processo ja tinha sido enviado (reenvio seguro, nada e duplicado).")
    public ResponseEntity<ProcessoIntegracao> enviar(@RequestBody EnvioProcessoIntegracao envio,
            @AuthenticationPrincipal AuthenticatedUser chave) {
        long espera = limitador.registrarEnvio(chave.tenantId().toString());
        if (espera > 0) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", String.valueOf(espera)).build();
        }
        EncaminhamentoIntegracaoService.ResultadoEnvio resultado = service.enviar(envio, chave.userId());
        return ResponseEntity.status(resultado.criado() ? HttpStatus.CREATED : HttpStatus.OK).body(resultado.processo());
    }

    @GetMapping("/processos/{numero}")
    @Operation(summary = "Situacao da entrega do processo",
            description = "codigoWorldTracer: OF (saiu para entrega), OD (entregue), UN (nao entregue); nulo antes da saida.")
    public ProcessoIntegracao consultar(@PathVariable String numero) {
        return service.consultar(numero);
    }

    @DeleteMapping("/processos/{numero}")
    @Operation(summary = "Cancela o envio, enquanto nenhum motorista assumiu a entrega")
    public ProcessoIntegracao cancelar(@PathVariable String numero, @AuthenticationPrincipal AuthenticatedUser chave) {
        return service.cancelar(numero, chave.userId());
    }
}
