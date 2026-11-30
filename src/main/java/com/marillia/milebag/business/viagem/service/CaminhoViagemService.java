package com.marillia.milebag.business.viagem.service;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.marillia.milebag.business.viagem.model.CaminhoViagemResponse;
import com.marillia.milebag.business.viagem.model.PosicaoViagem;
import com.marillia.milebag.business.viagem.model.Trajeto;
import com.marillia.milebag.business.viagem.model.TrajetoStatus;
import com.marillia.milebag.business.viagem.repository.PosicaoViagemRepository;
import com.marillia.milebag.business.viagem.repository.TrajetoRepository;
import com.marillia.milebag.core.config.security.AuthenticatedUser;
import com.marillia.milebag.core.config.security.Papeis;
import com.marillia.milebag.core.exception.RecursoNaoEncontradoException;

/**
 * Frente B1: devolve o caminho ja percorrido na viagem atual da entrega (pontos gravados pelo app, item 9) para o mapa
 * do motorista - e, depois, para o da empresa. So o motorista da viagem e o administrador da empresa veem.
 *
 * <p>Ficam de fora os pontos com precisao pior que {@link #PRECISAO_MAXIMA_METROS} (o mesmo corte do painel da empresa):
 * eles fariam o desenho "pular" para fora da estrada. Viagem muito longa e reduzida a {@link #PONTOS_MAXIMOS}, mantendo
 * o primeiro e o ultimo ponto.</p>
 */
@Service
public class CaminhoViagemService {

    static final int PONTOS_MAXIMOS = 2_000;
    static final double PRECISAO_MAXIMA_METROS = 100;

    private final PosicaoViagemRepository posicaoViagemRepository;
    private final TrajetoRepository trajetoRepository;
    private final SelecaoRotaProvider selecaoRotaProvider;

    public CaminhoViagemService(PosicaoViagemRepository posicaoViagemRepository, TrajetoRepository trajetoRepository,
            SelecaoRotaProvider selecaoRotaProvider) {
        this.posicaoViagemRepository = posicaoViagemRepository;
        this.trajetoRepository = trajetoRepository;
        this.selecaoRotaProvider = selecaoRotaProvider;
    }

    @Transactional(readOnly = true)
    public CaminhoViagemResponse caminho(UUID entregaId, AuthenticatedUser usuario) {
        Trajeto viagem = trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(entregaId).orElse(null);
        if (viagem == null) {
            return CaminhoViagemResponse.VAZIO;
        }
        exigirAcesso(viagem, usuario);
        // Tentativa encerrada por ocorrencia ou dispensa: a tentativa atual ainda nao tem viagem (como em ViagemService).
        if (viagem.encerradoSemSucesso()) {
            return CaminhoViagemResponse.VAZIO;
        }
        List<CaminhoViagemResponse.Ponto> pontos = posicaoViagemRepository.findByTrajetoIdOrderByDataHoraAsc(viagem.getId())
                .stream()
                .filter(CaminhoViagemService::precisaoAceitavel)
                .map(p -> new CaminhoViagemResponse.Ponto(p.getLatitude(), p.getLongitude(), p.getDataHora()))
                .toList();
        return new CaminhoViagemResponse(viagem.getStatus() == TrajetoStatus.EM_EXECUCAO, reduzir(pontos),
                selecaoRotaProvider.buscarDestino(entregaId).orElse(null));
    }

    /** Fora do motorista da viagem e do administrador da empresa, a viagem "nao existe" (nao revela que ha uma). */
    private static void exigirAcesso(Trajeto viagem, AuthenticatedUser usuario) {
        boolean administrador = Papeis.ADMINISTRADOR_TENANT.equals(usuario.papel());
        boolean motoristaDaViagem = Papeis.MOTORISTA.equals(usuario.papel()) && usuario.userId().equals(viagem.getMotoristaId());
        if (!administrador && !motoristaDaViagem) {
            throw new RecursoNaoEncontradoException("Esta entrega nao tem um trajeto iniciado.");
        }
    }

    private static boolean precisaoAceitavel(PosicaoViagem ponto) {
        return ponto.getPrecisaoMetros() == null || ponto.getPrecisaoMetros() <= PRECISAO_MAXIMA_METROS;
    }

    /** Um ponto a cada "passo", sempre com o ultimo: o desenho continua chegando ate onde o motorista esta. */
    private static List<CaminhoViagemResponse.Ponto> reduzir(List<CaminhoViagemResponse.Ponto> pontos) {
        if (pontos.size() <= PONTOS_MAXIMOS) {
            return pontos;
        }
        int passo = (int) Math.ceil((pontos.size() - 1) / (double) (PONTOS_MAXIMOS - 1));
        int ultimo = pontos.size() - 1;
        return IntStream.concat(IntStream.iterate(0, i -> i < ultimo, i -> i + passo), IntStream.of(ultimo))
                .mapToObj(pontos::get)
                .toList();
    }
}
