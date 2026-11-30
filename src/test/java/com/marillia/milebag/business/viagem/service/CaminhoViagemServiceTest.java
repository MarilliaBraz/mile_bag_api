package com.marillia.milebag.business.viagem.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.marillia.milebag.business.viagem.model.CaminhoViagemResponse;
import com.marillia.milebag.business.viagem.model.PosicaoViagem;
import com.marillia.milebag.business.viagem.model.Trajeto;
import com.marillia.milebag.business.viagem.repository.PosicaoViagemRepository;
import com.marillia.milebag.business.viagem.repository.TrajetoRepository;
import com.marillia.milebag.core.config.security.AuthenticatedUser;
import com.marillia.milebag.core.config.security.Papeis;
import com.marillia.milebag.core.exception.RecursoNaoEncontradoException;
import com.marillia.milebag.core.geo.Coordenada;

/** Frente B1: o caminho ja percorrido na viagem, para desenhar no mapa. */
@ExtendWith(MockitoExtension.class)
class CaminhoViagemServiceTest {

    private static final UUID MOTORISTA = UUID.randomUUID();
    private static final UUID ENTREGA = UUID.randomUUID();
    private static final Instant INICIO = Instant.parse("2026-11-30T12:00:00Z");

    @Mock
    private PosicaoViagemRepository posicaoViagemRepository;
    @Mock
    private TrajetoRepository trajetoRepository;
    @Mock
    private SelecaoRotaProvider selecaoRotaProvider;

    private CaminhoViagemService service;
    private Trajeto viagem;

    @BeforeEach
    void setUp() {
        service = new CaminhoViagemService(posicaoViagemRepository, trajetoRepository, selecaoRotaProvider);
        viagem = new Trajeto(ENTREGA, MOTORISTA, INICIO);
        viagem.setId(UUID.randomUUID());
    }

    private static AuthenticatedUser usuario(UUID id, String papel) {
        return new AuthenticatedUser(id, UUID.randomUUID(), papel);
    }

    private PosicaoViagem ponto(int segundos, Double precisao) {
        return new PosicaoViagem(viagem.getId(), -16.6 - segundos / 100_000.0, -49.2, precisao, INICIO.plusSeconds(segundos), "p" + segundos);
    }

    @Test
    void motoristaDaViagemRecebeOsPontosEmOrdemSemOsImprecisos() {
        when(trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(ENTREGA)).thenReturn(Optional.of(viagem));
        when(posicaoViagemRepository.findByTrajetoIdOrderByDataHoraAsc(viagem.getId()))
                .thenReturn(List.of(ponto(0, 8.0), ponto(15, 350.0), ponto(30, null), ponto(45, 20.0)));

        CaminhoViagemResponse caminho = service.caminho(ENTREGA, usuario(MOTORISTA, Papeis.MOTORISTA));

        assertThat(caminho.pontos()).extracting(CaminhoViagemResponse.Ponto::dataHora)
                .containsExactly(INICIO, INICIO.plusSeconds(30), INICIO.plusSeconds(45));
        assertThat(caminho.emAndamento()).isTrue();
    }

    @Test
    void administradorDaEmpresaTambemVeOCaminho() {
        when(trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(ENTREGA)).thenReturn(Optional.of(viagem));
        when(posicaoViagemRepository.findByTrajetoIdOrderByDataHoraAsc(viagem.getId())).thenReturn(List.of(ponto(0, 8.0)));

        CaminhoViagemResponse caminho = service.caminho(ENTREGA, usuario(UUID.randomUUID(), Papeis.ADMINISTRADOR_TENANT));

        assertThat(caminho.pontos()).hasSize(1);
    }

    @Test
    void caminhoTrazODestinoDaEntregaParaOMapaDaEmpresa() {
        Coordenada destino = new Coordenada(-17.74, -48.62);
        when(trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(ENTREGA)).thenReturn(Optional.of(viagem));
        when(posicaoViagemRepository.findByTrajetoIdOrderByDataHoraAsc(viagem.getId())).thenReturn(List.of(ponto(0, 8.0)));
        when(selecaoRotaProvider.buscarDestino(ENTREGA)).thenReturn(Optional.of(destino));

        CaminhoViagemResponse caminho = service.caminho(ENTREGA, usuario(UUID.randomUUID(), Papeis.ADMINISTRADOR_TENANT));

        assertThat(caminho.destino()).isEqualTo(destino);
    }

    @Test
    void outroMotoristaNaoVeOCaminho() {
        when(trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(ENTREGA)).thenReturn(Optional.of(viagem));

        assertThatThrownBy(() -> service.caminho(ENTREGA, usuario(UUID.randomUUID(), Papeis.MOTORISTA)))
                .isInstanceOf(RecursoNaoEncontradoException.class);
    }

    @Test
    void funcionarioDeCompanhiaNaoVeOCaminho() {
        when(trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(ENTREGA)).thenReturn(Optional.of(viagem));

        assertThatThrownBy(() -> service.caminho(ENTREGA, usuario(UUID.randomUUID(), Papeis.FUNCIONARIO_COMPANHIA)))
                .isInstanceOf(RecursoNaoEncontradoException.class);
    }

    @Test
    void entregaSemViagemDevolveCaminhoVazio() {
        when(trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(ENTREGA)).thenReturn(Optional.empty());

        CaminhoViagemResponse caminho = service.caminho(ENTREGA, usuario(MOTORISTA, Papeis.MOTORISTA));

        assertThat(caminho.pontos()).isEmpty();
        assertThat(caminho.emAndamento()).isFalse();
    }

    @Test
    void viagemEncerradaPorOcorrenciaNaoMostraOCaminhoAntigo() {
        ReflectionTestUtils.setField(viagem, "ocorrenciaId", UUID.randomUUID());
        when(trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(ENTREGA)).thenReturn(Optional.of(viagem));

        CaminhoViagemResponse caminho = service.caminho(ENTREGA, usuario(MOTORISTA, Papeis.MOTORISTA));

        assertThat(caminho.pontos()).isEmpty();
    }

    @Test
    void viagemLongaEReduzidaMantendoOPrimeiroEOUltimoPonto() {
        int total = CaminhoViagemService.PONTOS_MAXIMOS * 3 + 7;
        List<PosicaoViagem> muitos = IntStream.range(0, total).mapToObj(i -> ponto(i * 15, 8.0)).toList();
        when(trajetoRepository.findFirstByEntregaIdOrderByDataInicioDesc(ENTREGA)).thenReturn(Optional.of(viagem));
        when(posicaoViagemRepository.findByTrajetoIdOrderByDataHoraAsc(viagem.getId())).thenReturn(muitos);

        CaminhoViagemResponse caminho = service.caminho(ENTREGA, usuario(MOTORISTA, Papeis.MOTORISTA));

        assertThat(caminho.pontos()).hasSizeLessThanOrEqualTo(CaminhoViagemService.PONTOS_MAXIMOS);
        assertThat(caminho.pontos().get(0).dataHora()).isEqualTo(INICIO);
        assertThat(caminho.pontos().get(caminho.pontos().size() - 1).dataHora()).isEqualTo(INICIO.plusSeconds((total - 1) * 15L));
    }
}
