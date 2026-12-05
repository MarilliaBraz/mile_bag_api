package com.marillia.milebag.business.entrega.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.marillia.milebag.business.bdo.model.Bdo;
import com.marillia.milebag.business.bdo.model.StatusConferencia;
import com.marillia.milebag.business.bdo.service.BdoService;
import com.marillia.milebag.business.entrega.bagagemcarona.BagagemCarona;
import com.marillia.milebag.business.entrega.bagagemcarona.BagagemCaronaRepository;
import com.marillia.milebag.business.entrega.mapper.EntregaMapper;
import com.marillia.milebag.business.entrega.model.Entrega;
import com.marillia.milebag.business.entrega.model.EntregaStatus;
import com.marillia.milebag.business.entrega.model.JanelaReagendamento;
import com.marillia.milebag.business.entrega.repository.EntregaRepository;
import com.marillia.milebag.core.config.security.AuthenticatedUser;
import com.marillia.milebag.core.config.security.Papeis;
import com.marillia.milebag.core.exception.AcessoNegadoException;
import com.marillia.milebag.core.exception.ConflitoException;
import com.marillia.milebag.core.exception.RecursoNaoEncontradoException;

/**
 * Cobre os metodos adicionados no refactor de acoplamento: EntregaService
 * passa a ser o unico ponto de escrita em Entrega para outros dominios
 * (viagem/comprovante/ocorrencia chamavam entregaRepository.save direto
 * antes) e passa a consultar Bdo via BdoService em vez de BdoRepository.
 */
@ExtendWith(MockitoExtension.class)
class EntregaServiceTest {

    @Mock
    private EntregaRepository entregaRepository;
    @Mock
    private BdoService bdoService;
    @Mock
    private EntregaMapper entregaMapper;
    @Mock
    private BagagemCaronaRepository bagagemCaronaRepository;

    @Mock
    private com.marillia.milebag.business.tenant.service.UsuarioConsultaService usuarioConsultaService;

    @InjectMocks
    private EntregaService entregaService;

    /** V52: o motorista dos testes tem base (o BDO de teste nao tem, entao qualquer base serve). */
    @org.junit.jupiter.api.BeforeEach
    void motoristaComBase() {
        org.mockito.Mockito.lenient().when(usuarioConsultaService.baseDoMotorista(any())).thenReturn(Optional.of(UUID.randomUUID()));
    }

    @Test
    void motoristaSemBaseNaoAssume() {
        UUID bdoId = UUID.randomUUID();
        UUID motorista = UUID.randomUUID();
        Bdo bdo = new Bdo();
        bdo.setStatusConferencia(StatusConferencia.CONFIRMADO);
        when(bdoService.travar(bdoId)).thenReturn(Optional.of(bdo));
        when(usuarioConsultaService.baseDoMotorista(motorista)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> entregaService.autoatribuir(bdoId, motorista))
                .isInstanceOf(ConflitoException.class)
                .hasMessageStartingWith("Sua empresa ainda nao definiu a sua base.");
        verify(entregaRepository, never()).autoatribuirSeDisponivel(any(), any(), any(), any());
    }

    private Entrega novaEntrega(UUID id, EntregaStatus status) {
        Entrega entrega = new Entrega();
        entrega.setId(id);
        entrega.setBdoId(UUID.randomUUID());
        entrega.setStatus(status);
        return entrega;
    }

    @Test
    void marcarEmAndamentoAtualizaStatusEPersiste() {
        UUID entregaId = UUID.randomUUID();
        Entrega entrega = novaEntrega(entregaId, EntregaStatus.ATRIBUIDA);
        when(entregaRepository.findForUpdateById(entregaId)).thenReturn(Optional.of(entrega));

        entregaService.marcarEmAndamento(entregaId);

        assertThat(entrega.getStatus()).isEqualTo(EntregaStatus.EM_ANDAMENTO);
        verify(entregaRepository).save(entrega);
    }

    @Test
    void marcarEncerradaComSucessoAtualizaStatusEPersiste() {
        UUID entregaId = UUID.randomUUID();
        Entrega entrega = novaEntrega(entregaId, EntregaStatus.EM_ANDAMENTO);
        when(entregaRepository.findForUpdateById(entregaId)).thenReturn(Optional.of(entrega));

        entregaService.marcarEncerradaComSucesso(entregaId);

        assertThat(entrega.getStatus()).isEqualTo(EntregaStatus.ENCERRADA_COM_SUCESSO);
        verify(entregaRepository).save(entrega);
    }

    @Test
    void reabrirParaNovaTentativaLimpaMotoristaEReabre() {
        UUID entregaId = UUID.randomUUID();
        Entrega entrega = novaEntrega(entregaId, EntregaStatus.EM_ANDAMENTO);
        entrega.setMotoristaResponsavel(UUID.randomUUID());
        when(entregaRepository.findForUpdateById(entregaId)).thenReturn(Optional.of(entrega));

        entregaService.reabrirParaNovaTentativa(entregaId, null);

        assertThat(entrega.getStatus()).isEqualTo(EntregaStatus.REABERTA);
        assertThat(entrega.getMotoristaResponsavel()).isNull();
        verify(entregaRepository).save(entrega);
    }

    @Test
    void devolverAposDispensaUsaAAtualizacaoCondicionalComOStatusCerto() {
        UUID entregaId = UUID.randomUUID();
        UUID motoristaId = UUID.randomUUID();
        when(entregaRepository.devolverSeAindaDoMotorista(entregaId, motoristaId, "AGUARDANDO_ATRIBUICAO")).thenReturn(1);
        when(entregaRepository.devolverSeAindaDoMotorista(entregaId, motoristaId, "REABERTA")).thenReturn(1);

        entregaService.devolverAposDispensa(entregaId, motoristaId, false);
        entregaService.devolverAposDispensa(entregaId, motoristaId, true);

        verify(entregaRepository).devolverSeAindaDoMotorista(entregaId, motoristaId, "AGUARDANDO_ATRIBUICAO");
        verify(entregaRepository).devolverSeAindaDoMotorista(entregaId, motoristaId, "REABERTA");
    }

    /** Concluida (ou ja dispensada) no mesmo instante: nada muda e a dispensa inteira e desfeita. */
    @Test
    void devolverAposDispensaFalhaSeAEntregaJaMudou() {
        UUID entregaId = UUID.randomUUID();
        UUID motoristaId = UUID.randomUUID();
        when(entregaRepository.devolverSeAindaDoMotorista(entregaId, motoristaId, "REABERTA")).thenReturn(0);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> entregaService.devolverAposDispensa(entregaId, motoristaId, true))
                .isInstanceOf(com.marillia.milebag.core.exception.ConflitoException.class);
    }

    @Test
    void reabrirComReagendamentoGuardaJanelaENovaOcorrenciaSemJanelaADescarta() {
        UUID entregaId = UUID.randomUUID();
        Entrega entrega = novaEntrega(entregaId, EntregaStatus.EM_ANDAMENTO);
        when(entregaRepository.findForUpdateById(entregaId)).thenReturn(Optional.of(entrega));
        JanelaReagendamento janela =
                new JanelaReagendamento(Instant.parse("2026-10-23T17:00:00Z"), Instant.parse("2026-10-23T19:00:00Z"));

        entregaService.reabrirParaNovaTentativa(entregaId, janela);
        assertThat(entrega.janelaReagendamento()).isEqualTo(janela);

        entregaService.reabrirParaNovaTentativa(entregaId, null);
        assertThat(entrega.janelaReagendamento()).isNull();
    }

    @Test
    void marcarEmAndamentoLancaQuandoEntregaNaoExiste() {
        UUID entregaId = UUID.randomUUID();
        when(entregaRepository.findForUpdateById(entregaId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> entregaService.marcarEmAndamento(entregaId))
                .isInstanceOf(RecursoNaoEncontradoException.class);
        verify(entregaRepository, never()).save(any());
    }

    @Test
    void buscarPorIdDelegaParaRepository() {
        UUID entregaId = UUID.randomUUID();
        Entrega entrega = novaEntrega(entregaId, EntregaStatus.AGUARDANDO_ATRIBUICAO);
        when(entregaRepository.findById(entregaId)).thenReturn(Optional.of(entrega));

        assertThat(entregaService.buscarPorId(entregaId)).contains(entrega);
    }

    @Test
    void autoatribuirConsultaBdoViaBdoServiceEExigeConfirmado() {
        UUID bdoId = UUID.randomUUID();
        UUID motoristaId = UUID.randomUUID();
        Bdo bdo = new Bdo();
        bdo.setStatusConferencia(StatusConferencia.PENDENTE);
        when(bdoService.travar(bdoId)).thenReturn(Optional.of(bdo));

        assertThatThrownBy(() -> entregaService.autoatribuir(bdoId, motoristaId))
                .isInstanceOf(RecursoNaoEncontradoException.class);
        verify(entregaRepository, never()).autoatribuirSeDisponivel(any(), any(), any(), any());
    }

    @Test
    void autoatribuirLancaConflitoQuandoNenhumaLinhaAtualizada() {
        UUID bdoId = UUID.randomUUID();
        UUID motoristaId = UUID.randomUUID();
        Bdo bdo = new Bdo();
        bdo.setStatusConferencia(StatusConferencia.CONFIRMADO);
        when(bdoService.travar(bdoId)).thenReturn(Optional.of(bdo));
        when(entregaRepository.autoatribuirSeDisponivel(any(), any(), any(), any())).thenReturn(0);

        assertThatThrownBy(() -> entregaService.autoatribuir(bdoId, motoristaId))
                .isInstanceOf(ConflitoException.class);
    }

    @Test
    void autoatribuirRecusaBdoJaVinculadoComoBagagemCarona() {
        UUID bdoId = UUID.randomUUID();
        Bdo bdo = new Bdo();
        bdo.setStatusConferencia(StatusConferencia.CONFIRMADO);
        when(bdoService.travar(bdoId)).thenReturn(Optional.of(bdo));
        when(bagagemCaronaRepository.findByBdoId(bdoId)).thenReturn(Optional.of(new BagagemCarona(bdoId, UUID.randomUUID(), BigDecimal.ONE)));

        assertThatThrownBy(() -> entregaService.autoatribuir(bdoId, UUID.randomUUID())).isInstanceOf(ConflitoException.class);
        verify(entregaRepository, never()).autoatribuirSeDisponivel(any(), any(), any(), any());
    }

    /** V47: a entrega cancelada pela empresa nao volta a andar (viagem, comprovante, ocorrencia) - nem por corrida. */
    @Test
    void mudancasDeSituacaoRecusamAEntregaCanceladaComAMensagemDaEmpresa() {
        UUID entregaId = UUID.randomUUID();
        Entrega entrega = novaEntrega(entregaId, EntregaStatus.CANCELADA);
        when(entregaRepository.findForUpdateById(entregaId)).thenReturn(Optional.of(entrega));

        assertThatThrownBy(() -> entregaService.marcarEmAndamento(entregaId))
                .isInstanceOf(ConflitoException.class).hasMessage(EntregaService.MENSAGEM_CANCELADA);
        assertThatThrownBy(() -> entregaService.marcarEncerradaComSucesso(entregaId)).isInstanceOf(ConflitoException.class);
        assertThatThrownBy(() -> entregaService.reabrirParaNovaTentativa(entregaId, null)).isInstanceOf(ConflitoException.class);
        assertThat(entrega.getStatus()).isEqualTo(EntregaStatus.CANCELADA);
        verify(entregaRepository, never()).save(any());
    }

    @Test
    void cancelarBdoSemEntregaCriaUmaJaCancelada() {
        UUID bdoId = UUID.randomUUID();
        when(entregaRepository.findForUpdateByBdoId(bdoId)).thenReturn(Optional.empty());
        when(entregaRepository.criarCancelada(any(), any(), org.mockito.ArgumentMatchers.eq(bdoId))).thenReturn(1);

        EntregaService.EntregaCancelada cancelada = entregaService.cancelar(bdoId);

        assertThat(cancelada.entregaId()).isNotNull();
        assertThat(cancelada.motoristaAnterior()).isNull();
        assertThat(cancelada.estavaEmRota()).isFalse();
    }

    /** Um motorista assumiu o BDO no mesmo instante: o cancelamento nao pisa na entrega dele. */
    @Test
    void cancelarBdoQueUmMotoristaAcabouDeAssumirE409() {
        UUID bdoId = UUID.randomUUID();
        when(entregaRepository.findForUpdateByBdoId(bdoId)).thenReturn(Optional.empty());
        when(entregaRepository.criarCancelada(any(), any(), any())).thenReturn(0);

        assertThatThrownBy(() -> entregaService.cancelar(bdoId)).isInstanceOf(ConflitoException.class);
    }

    @Test
    void cancelarEntregaEmRotaTiraOMotoristaEDevolveQuemEstavaComEla() {
        UUID bdoId = UUID.randomUUID();
        UUID motorista = UUID.randomUUID();
        Entrega entrega = novaEntrega(UUID.randomUUID(), EntregaStatus.EM_ANDAMENTO);
        entrega.setMotoristaResponsavel(motorista);
        when(entregaRepository.findForUpdateByBdoId(bdoId)).thenReturn(Optional.of(entrega));

        EntregaService.EntregaCancelada cancelada = entregaService.cancelar(bdoId);

        assertThat(cancelada.entregaId()).isEqualTo(entrega.getId());
        assertThat(cancelada.motoristaAnterior()).isEqualTo(motorista);
        assertThat(cancelada.estavaEmRota()).isTrue();
        assertThat(entrega.getStatus()).isEqualTo(EntregaStatus.CANCELADA);
        assertThat(entrega.getMotoristaResponsavel()).isNull();
        verify(entregaRepository).save(entrega);
    }

    @Test
    void cancelarEntregaConcluidaOuJaCanceladaE409() {
        UUID concluida = UUID.randomUUID();
        UUID jaCancelada = UUID.randomUUID();
        when(entregaRepository.findForUpdateByBdoId(concluida))
                .thenReturn(Optional.of(novaEntrega(UUID.randomUUID(), EntregaStatus.ENCERRADA_COM_SUCESSO)));
        when(entregaRepository.findForUpdateByBdoId(jaCancelada))
                .thenReturn(Optional.of(novaEntrega(UUID.randomUUID(), EntregaStatus.CANCELADA)));

        assertThatThrownBy(() -> entregaService.cancelar(concluida)).isInstanceOf(ConflitoException.class);
        assertThatThrownBy(() -> entregaService.cancelar(jaCancelada)).isInstanceOf(ConflitoException.class);
        verify(entregaRepository, never()).save(any());
    }

    /** V52: o motorista so assume BDO da base dele (inclusive pela fila offline). */
    @Test
    void autoatribuirRecusaBdoDeOutraBase() {
        UUID bdoId = UUID.randomUUID();
        UUID motorista = UUID.randomUUID();
        Bdo bdo = new Bdo();
        bdo.setId(bdoId);
        bdo.setStatusConferencia(com.marillia.milebag.business.bdo.model.StatusConferencia.CONFIRMADO);
        bdo.setBaseId(UUID.randomUUID());
        when(bdoService.travar(bdoId)).thenReturn(java.util.Optional.of(bdo));
        when(usuarioConsultaService.baseDoMotorista(motorista)).thenReturn(java.util.Optional.of(UUID.randomUUID()));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> entregaService.autoatribuir(bdoId, motorista))
                .isInstanceOf(com.marillia.milebag.core.exception.ConflitoException.class)
                .hasMessage("Este BDO e de outra base.");
        org.mockito.Mockito.verifyNoInteractions(entregaRepository);
    }

    // Auditoria de seguranca (2026-12): quem pode agir numa entrega da propria empresa.
    private static Entrega entregaDoMotorista(UUID motoristaId) {
        Entrega entrega = new Entrega();
        entrega.setId(UUID.randomUUID());
        entrega.setMotoristaResponsavel(motoristaId);
        return entrega;
    }

    @Test
    void exigirAcessoDeixaOMotoristaResponsavel() {
        UUID motoristaId = UUID.randomUUID();
        EntregaService.exigirAcesso(entregaDoMotorista(motoristaId), new AuthenticatedUser(motoristaId, null, Papeis.MOTORISTA));
    }

    @Test
    void exigirAcessoDeixaOAdministradorDaEmpresaEmQualquerEntrega() {
        EntregaService.exigirAcesso(entregaDoMotorista(UUID.randomUUID()),
                new AuthenticatedUser(UUID.randomUUID(), null, Papeis.ADMINISTRADOR_TENANT));
    }

    @Test
    void exigirAcessoRecusaOutroMotoristaDaMesmaEmpresa() {
        assertThatThrownBy(() -> EntregaService.exigirAcesso(entregaDoMotorista(UUID.randomUUID()),
                new AuthenticatedUser(UUID.randomUUID(), null, Papeis.MOTORISTA)))
                .isInstanceOf(AcessoNegadoException.class);
    }

    @Test
    void exigirAcessoRecusaEntregaSemMotoristaEPapelDeCompanhia() {
        UUID usuarioId = UUID.randomUUID();
        assertThatThrownBy(() -> EntregaService.exigirAcesso(entregaDoMotorista(null), new AuthenticatedUser(usuarioId, null, Papeis.MOTORISTA)))
                .isInstanceOf(AcessoNegadoException.class);
        assertThatThrownBy(() -> EntregaService.exigirAcesso(entregaDoMotorista(usuarioId),
                new AuthenticatedUser(usuarioId, null, Papeis.FUNCIONARIO_COMPANHIA)))
                .isInstanceOf(AcessoNegadoException.class);
    }

    @Test
    void exigirAcessoMostraAoMotoristaQueAEmpresaCancelouAEntrega() {
        // V47: o cancelamento tira o motorista da entrega; ele ve o motivo, nao um "nao pertence" generico.
        Entrega cancelada = entregaDoMotorista(null);
        cancelada.setStatus(EntregaStatus.CANCELADA);
        assertThatThrownBy(() -> EntregaService.exigirAcesso(cancelada,
                new AuthenticatedUser(UUID.randomUUID(), null, Papeis.MOTORISTA)))
                .isInstanceOf(ConflitoException.class)
                .hasMessage(EntregaService.MENSAGEM_CANCELADA);
    }

    @Test
    void exigirAcessoDeixaOAdministradorVerAEntregaCancelada() {
        Entrega cancelada = entregaDoMotorista(null);
        cancelada.setStatus(EntregaStatus.CANCELADA);
        EntregaService.exigirAcesso(cancelada, new AuthenticatedUser(UUID.randomUUID(), null, Papeis.ADMINISTRADOR_TENANT));
    }

    @Test
    void exigirAcessoPorIdDevolve404QuandoAEntregaNaoExiste() {
        UUID entregaId = UUID.randomUUID();
        when(entregaRepository.findById(entregaId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> entregaService.exigirAcesso(entregaId, new AuthenticatedUser(UUID.randomUUID(), null, Papeis.MOTORISTA)))
                .isInstanceOf(RecursoNaoEncontradoException.class);
    }
}
