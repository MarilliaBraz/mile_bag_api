package com.marillia.milebag.business.conferencia.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.marillia.milebag.business.bdo.model.Bdo;
import com.marillia.milebag.business.bdo.service.BdoService;
import com.marillia.milebag.business.conferencia.model.ConferenciaEtiqueta;
import com.marillia.milebag.business.conferencia.model.ConferenciaInformada;
import com.marillia.milebag.business.conferencia.model.ConferenciasDaEtapa;
import com.marillia.milebag.business.conferencia.model.EtiquetaDivergente;
import com.marillia.milebag.business.conferencia.model.MomentoConferencia;
import com.marillia.milebag.business.conferencia.model.MotivoConferencia;
import com.marillia.milebag.business.conferencia.model.OrigemConferencia;
import com.marillia.milebag.business.conferencia.model.ResultadoConferencia;
import com.marillia.milebag.business.conferencia.repository.ConferenciaEtiquetaRepository;
import com.marillia.milebag.business.entrega.bagagemcarona.BagagemCaronaService;
import com.marillia.milebag.business.entrega.model.Entrega;
import com.marillia.milebag.business.tenant.service.UsuarioConsultaService;
import com.marillia.milebag.core.exception.RegraNegocioException;

@ExtendWith(MockitoExtension.class)
class ConferenciaEtiquetaServiceTest {

    private static final String ESPERADA = "0957123456";
    private static final List<String> DO_BDO = List.of(ESPERADA);

    @Mock
    private ConferenciaEtiquetaRepository repository;
    @Mock
    private BdoService bdoService;
    @Mock
    private BagagemCaronaService bagagemCaronaService;
    @Mock
    private UsuarioConsultaService usuarioConsultaService;
    @Mock
    private ApplicationEventPublisher eventos;

    private ConferenciaEtiquetaService servico;

    @BeforeEach
    void setUp() {
        servico = new ConferenciaEtiquetaService(repository, bdoService, bagagemCaronaService, usuarioConsultaService, eventos, new ObjectMapper());
    }

    private static ConferenciaInformada mala(String esperado, String lido, MotivoConferencia motivo) {
        return new ConferenciaInformada(null, esperado, lido, OrigemConferencia.CODIGO_BARRAS, false, motivo, null);
    }

    @Test
    void numeroIgualConfere() {
        var avaliacao = ConferenciaEtiquetaService.avaliar(mala(ESPERADA, ESPERADA, null), DO_BDO, 1, false);

        assertThat(avaliacao.resultado()).isEqualTo(ResultadoConferencia.CONFERE);
        assertThat(avaliacao.motivo()).isNull();
    }

    @Test
    void numeroDiferenteExigeMotivoENuncaConfere() {
        assertThatThrownBy(() -> ConferenciaEtiquetaService.avaliar(mala(ESPERADA, "2957000001", null), DO_BDO, 1, false))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("motivo");

        var avaliacao = ConferenciaEtiquetaService.avaliar(mala(ESPERADA, "2957000001", MotivoConferencia.ETIQUETA_REENVIO), DO_BDO, 1, false);
        assertThat(avaliacao.resultado()).isEqualTo(ResultadoConferencia.DIVERGENTE);
        assertThat(avaliacao.motivo()).isEqualTo(MotivoConferencia.ETIQUETA_REENVIO);
    }

    /** O app nao decide: dizer que esperava o numero lido nao faz a mala conferir. */
    @Test
    void esperadoQueNaoEDoBdoNaoVale() {
        var avaliacao = ConferenciaEtiquetaService.avaliar(mala("2957000001", "2957000001", MotivoConferencia.ETIQUETA_REENVIO), DO_BDO, 1, false);

        assertThat(avaliacao.resultado()).isEqualTo(ResultadoConferencia.DIVERGENTE);
        assertThat(avaliacao.esperado()).isEqualTo(ESPERADA);
    }

    @Test
    void motivoDoSistemaInformadoPeloAppNaoVale() {
        assertThatThrownBy(() -> ConferenciaEtiquetaService.avaliar(mala(ESPERADA, "2957000001", MotivoConferencia.COMPANHIA_CONFIRMADA), DO_BDO, 1, false))
                .isInstanceOf(RegraNegocioException.class);
    }

    @Test
    void outroMotivoExigeDescricao() {
        assertThatThrownBy(() -> ConferenciaEtiquetaService.avaliar(mala(ESPERADA, "2957000001", MotivoConferencia.OUTRO), DO_BDO, 1, false))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("Descreva");
    }

    @Test
    void serieIgualSoConfereComACompanhiaConfirmada() {
        var semConfirmar = new ConferenciaInformada(null, "LA123456", ESPERADA, OrigemConferencia.DIGITADO, false, MotivoConferencia.BDO_COM_NUMERO_ERRADO, null);
        var confirmada = new ConferenciaInformada(null, "LA123456", ESPERADA, OrigemConferencia.DIGITADO, true, null, null);

        assertThat(ConferenciaEtiquetaService.avaliar(semConfirmar, List.of("LA123456"), 1, false).resultado())
                .isEqualTo(ResultadoConferencia.DIVERGENTE);
        var avaliacao = ConferenciaEtiquetaService.avaliar(confirmada, List.of("LA123456"), 1, false);
        assertThat(avaliacao.resultado()).isEqualTo(ResultadoConferencia.CONFERE);
        assertThat(avaliacao.motivo()).isEqualTo(MotivoConferencia.COMPANHIA_CONFIRMADA);
    }

    @Test
    void bdoSemAEtiquetaDaMalaFicaNaoConferidaComONumeroGuardado() {
        var semNenhuma = ConferenciaEtiquetaService.avaliar(mala(null, "2957000001", null), List.of(), null, false);
        var segundaMala = ConferenciaEtiquetaService.avaliar(mala(null, "2957000001", null), DO_BDO, 2, false);

        assertThat(List.of(semNenhuma, segundaMala)).allSatisfy(avaliacao -> {
            assertThat(avaliacao.resultado()).isEqualTo(ResultadoConferencia.NAO_CONFERIDA);
            assertThat(avaliacao.motivo()).isEqualTo(MotivoConferencia.BDO_SEM_ETIQUETA);
            assertThat(avaliacao.lido()).isEqualTo("2957000001");
        });
    }

    @Test
    void semLeituraFicaNaoConferidaComMotivo() {
        var avaliacao = ConferenciaEtiquetaService.avaliar(mala(ESPERADA, " ", MotivoConferencia.SEM_ETIQUETA), DO_BDO, 1, false);

        assertThat(avaliacao.resultado()).isEqualTo(ResultadoConferencia.NAO_CONFERIDA);
        assertThat(avaliacao.origem()).isEqualTo(OrigemConferencia.SEM_LEITURA);
    }

    /** A retirada feita sem internet ja aconteceu: falta de motivo nao pode prende-la na fila. */
    @Test
    void daFilaOfflineSemMotivoEAceita() {
        var avaliacao = ConferenciaEtiquetaService.avaliar(mala(ESPERADA, "2957000001", null), DO_BDO, 1, true);

        assertThat(avaliacao.resultado()).isEqualTo(ResultadoConferencia.DIVERGENTE);
        assertThat(avaliacao.motivo()).isEqualTo(MotivoConferencia.NAO_INFORMADO);
    }

    @Test
    void divergenciaEGravadaEAvisaAEmpresa() {
        Entrega entrega = entregaComBdo();
        UUID motorista = UUID.randomUUID();
        UUID retirada = UUID.randomUUID();
        when(usuarioConsultaService.nomeParaExibicao(motorista)).thenReturn(Optional.of("Ana"));
        when(usuarioConsultaService.emailsDosAdministradoresAtivos()).thenReturn(List.of("admin@empresa.com"));

        servico.registrar(entrega, MomentoConferencia.RETIRADA, retirada, motorista,
                new ConferenciasDaEtapa(List.of(mala(ESPERADA, "2957000001", MotivoConferencia.ETIQUETA_REENVIO)), false), Instant.now());

        assertThat(salvas()).singleElement().satisfies(conferencia -> {
            assertThat(conferencia.getRetiradaId()).isEqualTo(retirada);
            assertThat(conferencia.getComprovanteId()).isNull();
            assertThat(conferencia.getBdoId()).isEqualTo(entrega.getBdoId());
        });
        ArgumentCaptor<EtiquetaDivergente> evento = ArgumentCaptor.forClass(EtiquetaDivergente.class);
        verify(eventos).publishEvent(evento.capture());
        assertThat(evento.getValue().destinatarios()).containsExactly("admin@empresa.com");
        assertThat(NotificadorEtiquetaDivergente.corpo(evento.getValue())).contains("na retirada", "GYN-1", ESPERADA, "2957000001", "rush", "Ana");
    }

    @Test
    void etiquetaCertaNaoAvisaNinguem() {
        servico.registrar(entregaComBdo(), MomentoConferencia.ENTREGA, UUID.randomUUID(), UUID.randomUUID(),
                new ConferenciasDaEtapa(List.of(mala(ESPERADA, ESPERADA, null)), false), Instant.now());

        assertThat(salvas()).hasSize(1);
        verify(eventos, never()).publishEvent(any());
    }

    @Test
    void caronaDesvinculadaEIgnorada() {
        Entrega entrega = new Entrega();
        entrega.setId(UUID.randomUUID());
        when(bagagemCaronaService.listarPorEntrega(entrega.getId())).thenReturn(List.of());
        var daCarona = new ConferenciaInformada(UUID.randomUUID(), ESPERADA, ESPERADA, OrigemConferencia.DIGITADO, false, null, null);

        servico.registrar(entrega, MomentoConferencia.RETIRADA, UUID.randomUUID(), UUID.randomUUID(),
                new ConferenciasDaEtapa(List.of(daCarona), false), Instant.now());

        assertThat(salvas()).isEmpty();
    }

    @Test
    void appAntigoSemConferenciaNaoGravaNada() {
        servico.registrar(new Entrega(), MomentoConferencia.RETIRADA, UUID.randomUUID(), UUID.randomUUID(), servico.ler(null), Instant.now());

        verifyNoInteractions(repository, eventos);
    }

    @Test
    void leOJsonDoAppERecusaOInvalido() {
        var lida = servico.ler("[{\"numeroEsperado\":\"LA123456\",\"numeroLido\":\"0957123456\",\"origem\":\"CODIGO_BARRAS\",\"companhiaConfirmada\":true}]");

        assertThat(lida.malas()).singleElement().satisfies(m -> assertThat(m.companhiaConfirmada()).isTrue());
        assertThatThrownBy(() -> servico.ler("[null]")).isInstanceOf(RegraNegocioException.class);
        assertThatThrownBy(() -> servico.ler("{")).isInstanceOf(RegraNegocioException.class);
    }

    private Entrega entregaComBdo() {
        Entrega entrega = new Entrega();
        entrega.setId(UUID.randomUUID());
        entrega.setBdoId(UUID.randomUUID());
        Bdo bdo = new Bdo();
        bdo.setNumero("GYN-1");
        bdo.setEtiquetaBagagem(ESPERADA);
        when(bdoService.buscarPorId(entrega.getBdoId())).thenReturn(Optional.of(bdo));
        return entrega;
    }

    @SuppressWarnings("unchecked")
    private List<ConferenciaEtiqueta> salvas() {
        ArgumentCaptor<Iterable<ConferenciaEtiqueta>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(repository).saveAll(captor.capture());
        return (List<ConferenciaEtiqueta>) captor.getValue();
    }
}
