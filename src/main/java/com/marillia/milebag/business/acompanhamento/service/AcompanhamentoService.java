package com.marillia.milebag.business.acompanhamento.service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.marillia.milebag.business.acompanhamento.model.AcompanhamentoResponse;
import com.marillia.milebag.business.acompanhamento.model.EtapaAcompanhamento;
import com.marillia.milebag.business.bdo.model.Bdo;
import com.marillia.milebag.business.bdo.service.BdoService;
import com.marillia.milebag.business.configuracao.service.IdentidadeVisualTenantService;
import com.marillia.milebag.business.configuracao.service.IdentidadeVisualTenantService.LogotipoArquivo;
import com.marillia.milebag.business.entrega.model.Entrega;
import com.marillia.milebag.business.entrega.model.EntregaStatus;
import com.marillia.milebag.business.entrega.model.JanelaReagendamento;
import com.marillia.milebag.business.entrega.service.EntregaService;
import com.marillia.milebag.business.rota.service.RotaService;
import com.marillia.milebag.business.tenant.service.TenantService;
import com.marillia.milebag.business.viagem.model.LinkAcompanhamento;
import com.marillia.milebag.business.viagem.model.Trajeto;
import com.marillia.milebag.business.viagem.service.AcompanhamentoViagem;
import com.marillia.milebag.business.viagem.service.ViagemService;
import com.marillia.milebag.core.exception.RecursoNaoEncontradoException;

/**
 * Monta a pagina publica "Acompanhe sua bagagem" (HU31) a partir do link da tentativa. Le os outros dominios so
 * pelos services deles (CONVENTIONS.md 2.1). {@link #consultar} e {@link #logotipo} rodam com o
 * {@code TenantContext} do tenant dono do link ja definido por quem chama (AcompanhamentoController): toda leitura
 * alem do proprio link segue sob RLS.
 */
@Service
public class AcompanhamentoService {

    private final AcompanhamentoViagem acompanhamentoViagem;
    private final ViagemService viagemService;
    private final EntregaService entregaService;
    private final BdoService bdoService;
    private final RotaService rotaService;
    private final TenantService tenantService;
    private final IdentidadeVisualTenantService identidadeVisualTenantService;
    /** Por quanto tempo o link publico vale depois de criado (auditoria de seguranca, 2026-12). */
    private final Duration validade;

    public AcompanhamentoService(
            AcompanhamentoViagem acompanhamentoViagem,
            ViagemService viagemService,
            EntregaService entregaService,
            BdoService bdoService,
            RotaService rotaService,
            TenantService tenantService,
            IdentidadeVisualTenantService identidadeVisualTenantService,
            @Value("${milebag.acompanhamento.validade-dias:30}") long validadeDias) {
        this.acompanhamentoViagem = acompanhamentoViagem;
        this.viagemService = viagemService;
        this.entregaService = entregaService;
        this.bdoService = bdoService;
        this.rotaService = rotaService;
        this.tenantService = tenantService;
        this.identidadeVisualTenantService = identidadeVisualTenantService;
        this.validade = Duration.ofDays(validadeDias);
    }

    /** Link vencido responde como inexistente: um link repassado nao expoe a entrega para sempre. */
    public LinkAcompanhamento resolver(UUID codigo) {
        LinkAcompanhamento link = acompanhamentoViagem.buscarLink(codigo).orElseThrow(AcompanhamentoService::linkInvalido);
        if (link.getCriadoEm() != null && Instant.now().isAfter(link.getCriadoEm().plus(validade))) {
            throw linkInvalido();
        }
        return link;
    }

    @Transactional(readOnly = true)
    public AcompanhamentoResponse consultar(LinkAcompanhamento link) {
        Trajeto trajeto = viagemService.buscarTrajetoPorId(link.getTrajetoId()).orElseThrow(AcompanhamentoService::linkInvalido);
        Entrega entrega = entregaService.buscarPorId(link.getEntregaId()).orElseThrow(AcompanhamentoService::linkInvalido);
        String bdoNumero = bdoService.buscarPorId(entrega.getBdoId()).map(Bdo::getNumero).orElse(null);

        EtapaAcompanhamento etapa = etapa(trajeto, entrega);
        // RN16: posicao so com a tentativa em andamento (encerrar ja a apaga; aqui e a garantia na leitura).
        AcompanhamentoResponse.Posicao posicao = !etapa.encerrada() && trajeto.temPosicao()
                ? new AcompanhamentoResponse.Posicao(
                        trajeto.getPosicaoLatitude(), trajeto.getPosicaoLongitude(), trajeto.getPosicaoRegistradaEm())
                : null;
        // Auditoria de seguranca (2026-12): o destino (a casa do passageiro) so aparece com a tentativa em andamento.
        AcompanhamentoResponse.Ponto destino = etapa.encerrada() ? null : rotaService.buscarDestino(link.getEntregaId())
                .map(c -> new AcompanhamentoResponse.Ponto(c.latitude(), c.longitude()))
                .orElse(null);
        JanelaReagendamento janela = etapa == EtapaAcompanhamento.NAO_ENTREGUE ? entrega.janelaReagendamento() : null;

        return new AcompanhamentoResponse(
                empresa(link),
                bdoNumero,
                etapa,
                trajeto.getDataInicio(),
                posicao,
                destino,
                janela == null ? null : new AcompanhamentoResponse.Janela(janela.inicio(), janela.fim()),
                null);
    }

    @Transactional(readOnly = true)
    public LogotipoArquivo logotipo() {
        return identidadeVisualTenantService.carregarLogotipo();
    }

    /**
     * A tentativa sem sucesso vem primeiro: o link dela continua "nao entregue" (ocorrencia) ou "transferida"
     * (dispensa, V46) mesmo se outra tentativa entregar - o link e de uma viagem, nao da entrega.
     */
    private EtapaAcompanhamento etapa(Trajeto trajeto, Entrega entrega) {
        if (trajeto.encerradoPorCancelamento()) {
            return EtapaAcompanhamento.ENCERRADO;
        }
        if (trajeto.encerradoPorOcorrencia()) {
            return EtapaAcompanhamento.NAO_ENTREGUE;
        }
        if (trajeto.encerradoSemSucesso()) {
            return EtapaAcompanhamento.TRANSFERIDA;
        }
        if (entrega.getStatus() == EntregaStatus.ENCERRADA_COM_SUCESSO) {
            return EtapaAcompanhamento.ENTREGUE;
        }
        return viagemService.marcoMaisRecenteDoTrajeto(trajeto.getId())
                .map(EtapaAcompanhamento::valueOf)
                .orElse(EtapaAcompanhamento.VIAGEM_INICIADA);
    }

    private AcompanhamentoResponse.Empresa empresa(LinkAcompanhamento link) {
        boolean temLogotipo = identidadeVisualTenantService.buscar().map(i -> i.getLogotipoPath() != null).orElse(false);
        return new AcompanhamentoResponse.Empresa(
                tenantService.buscar(link.getTenantId()).getNome(),
                temLogotipo ? "/api/v1/acompanhamento/" + link.getCodigo() + "/logotipo" : null);
    }

    private static RecursoNaoEncontradoException linkInvalido() {
        return new RecursoNaoEncontradoException("Link de acompanhamento invalido.");
    }
}
