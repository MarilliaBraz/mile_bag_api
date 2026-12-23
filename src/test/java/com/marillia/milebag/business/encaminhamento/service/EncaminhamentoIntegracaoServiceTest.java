package com.marillia.milebag.business.encaminhamento.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import com.marillia.milebag.business.bdo.model.CamposExtraidosBdo;
import com.marillia.milebag.business.bdo.service.BdoService;
import com.marillia.milebag.business.encaminhamento.model.BagagemEncaminhada;
import com.marillia.milebag.business.encaminhamento.model.EncaminhamentoEntrega;
import com.marillia.milebag.business.encaminhamento.model.EnvioProcessoIntegracao;
import com.marillia.milebag.business.encaminhamento.model.EtapaEntrega;
import com.marillia.milebag.business.encaminhamento.model.OrigemEncaminhamento;
import com.marillia.milebag.business.encaminhamento.model.ProcessoIntegracao;
import com.marillia.milebag.business.encaminhamento.model.TipoVoo;
import com.marillia.milebag.business.encaminhamento.repository.EncaminhamentoEntregaRepository;
import com.marillia.milebag.business.tenant.model.Tenant;
import com.marillia.milebag.business.tenant.repository.TenantRepository;
import com.marillia.milebag.core.config.security.TenantContext;
import com.marillia.milebag.core.exception.ConflitoException;
import com.marillia.milebag.core.exception.RegraNegocioException;

@ExtendWith(MockitoExtension.class)
class EncaminhamentoIntegracaoServiceTest {

    @Mock
    private EncaminhamentoEntregaRepository repository;
    @Mock
    private ParceriaEntregaService parceriaService;
    @Mock
    private TenantRepository tenantRepository;
    @Mock
    private BdoService bdoService;
    @Mock
    private ApplicationEventPublisher eventos;

    private EncaminhamentoIntegracaoService service;
    private final Tenant companhia = comId(Tenant.companhiaAerea("exemplo", "Linhas Aereas Exemplo", "ZZ"));
    private final Tenant empresa = comId(new Tenant("entregas-rapidas", "Entregas Rapidas"));
    private final UUID chave = UUID.randomUUID();
    private final UUID bdoId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new EncaminhamentoIntegracaoService(repository, parceriaService, tenantRepository, bdoService, eventos);
        TenantContext.set(companhia.getId());
        lenient().when(tenantRepository.findById(companhia.getId())).thenReturn(Optional.of(companhia));
        lenient().when(tenantRepository.findById(empresa.getId())).thenReturn(Optional.of(empresa));
        lenient().when(parceriaService.saoParceiras(companhia.getId(), empresa.getId())).thenReturn(true);
        lenient().when(repository.saveAndFlush(any(EncaminhamentoEntrega.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(repository.findFirstByCompanhiaIdAndNumeroProcessoAndOrigemAndEtapaNot(
                any(), any(), eq(OrigemEncaminhamento.INTEGRACAO), eq(EtapaEntrega.CANCELADO))).thenReturn(Optional.empty());
    }

    @AfterEach
    void limpar() {
        TenantContext.clear();
    }

    @Test
    void enviaProcessoSemBagagemCriandoOBdoNaEmpresa() {
        AtomicReference<UUID> tenantNoBdo = new AtomicReference<>();
        when(bdoService.criarPorCompanhia(any())).thenAnswer(i -> {
            tenantNoBdo.set(TenantContext.get());
            return bdoId;
        });

        var resultado = service.enviar(envio(" gynzz12345 ", null), chave);

        assertThat(resultado.criado()).isTrue();
        assertThat(tenantNoBdo.get()).isEqualTo(empresa.getId());
        assertThat(TenantContext.get()).isEqualTo(companhia.getId());
        ArgumentCaptor<EncaminhamentoEntrega> salvo = ArgumentCaptor.forClass(EncaminhamentoEntrega.class);
        verify(repository).saveAndFlush(salvo.capture());
        assertThat(salvo.getValue().getBagagemId()).isNull();
        assertThat(salvo.getValue().getOrigem()).isEqualTo(OrigemEncaminhamento.INTEGRACAO);
        assertThat(salvo.getValue().getNumeroProcesso()).isEqualTo("GYNZZ12345");
        assertThat(salvo.getValue().getEncaminhadoPor()).isEqualTo(chave);
        assertThat(resultado.processo().etapa()).isEqualTo(EtapaEntrega.AGUARDANDO_MOTORISTA);
        assertThat(resultado.processo().codigoWorldTracer()).isNull();
        assertThat(resultado.processo().empresaNome()).isEqualTo("Entregas Rapidas");
    }

    @Test
    void reenvioDoMesmoProcessoDevolveOExistenteSemCriarOutroBdo() {
        EncaminhamentoEntrega existente = EncaminhamentoEntrega.daIntegracao(companhia.getId(), empresa.getId(), bdoId, "GYNZZ12345",
                "Maria", "Rua A, 1", chave, java.time.Instant.now(), java.time.Instant.now(), TipoVoo.DOMESTICO);
        when(repository.findFirstByCompanhiaIdAndNumeroProcessoAndOrigemAndEtapaNot(
                companhia.getId(), "GYNZZ12345", OrigemEncaminhamento.INTEGRACAO, EtapaEntrega.CANCELADO)).thenReturn(Optional.of(existente));

        var resultado = service.enviar(envio("GYNZZ12345", null), chave);

        assertThat(resultado.criado()).isFalse();
        assertThat(resultado.processo().id()).isEqualTo(existente.getId());
        verify(bdoService, never()).criarPorCompanhia(any());
    }

    @Test
    void completaOsCamposPeloTelexEOsInformadosValemSobreOsLidos() {
        CamposExtraidosBdo lidos = new CamposExtraidosBdo("GYNZZ55555", "JOAO LIDO", "RUA LIDA 10", "ZZ", "62999998888", null, "ZZ123456",
                null, "GOIANIA", "GO", "74000000", null, "GYN", "ZZ1234", null, 2, null, null);
        when(bdoService.lerTexto("TELEX")).thenReturn(lidos);
        when(bdoService.criarPorCompanhia(any())).thenReturn(bdoId);
        EnvioProcessoIntegracao envio = new EnvioProcessoIntegracao(empresa.getId(), null, "Joao Informado", null, null, null, null,
                null, null, "TELEX");

        service.enviar(envio, chave);

        ArgumentCaptor<CamposExtraidosBdo> campos = ArgumentCaptor.forClass(CamposExtraidosBdo.class);
        verify(bdoService).criarPorCompanhia(campos.capture());
        assertThat(campos.getValue().numero()).isEqualTo("GYNZZ55555");
        assertThat(campos.getValue().passageiroNome()).isEqualTo("Joao Informado");
        assertThat(campos.getValue().enderecoEntrega()).isEqualTo("RUA LIDA 10");
        assertThat(campos.getValue().cidade()).isEqualTo("GOIANIA");
        assertThat(campos.getValue().quantidadeMalas()).isEqualTo(2);
        assertThat(campos.getValue().companhiaAerea()).isEqualTo("Linhas Aereas Exemplo (ZZ)");
    }

    @Test
    void recusaEmpresaQueNaoEParceira() {
        UUID outra = UUID.randomUUID();
        EnvioProcessoIntegracao envio = new EnvioProcessoIntegracao(outra, "GYNZZ12345", "Maria", "Rua A, 1", null, null, null, null,
                null, null);

        assertThatThrownBy(() -> service.enviar(envio, chave)).isInstanceOf(RegraNegocioException.class).hasMessageContaining("parceira");
        verify(bdoService, never()).criarPorCompanhia(any());
    }

    @Test
    void envioSimultaneoDoMesmoProcessoViraConflito() {
        when(bdoService.criarPorCompanhia(any())).thenReturn(bdoId);
        when(repository.saveAndFlush(any(EncaminhamentoEntrega.class))).thenThrow(new DataIntegrityViolationException("uk"));

        assertThatThrownBy(() -> service.enviar(envio("GYNZZ12345", null), chave)).isInstanceOf(ConflitoException.class);
    }

    @Test
    void avisaOPassageiroCitandoOProcessoQuandoNaoHaEtiqueta() {
        when(bdoService.criarPorCompanhia(any())).thenReturn(bdoId);

        service.enviar(envio("GYNZZ12345", "maria@exemplo.com"), chave);

        ArgumentCaptor<BagagemEncaminhada> evento = ArgumentCaptor.forClass(BagagemEncaminhada.class);
        verify(eventos).publishEvent(evento.capture());
        assertThat(evento.getValue().identificacao()).isEqualTo("processo GYNZZ12345");
    }

    @Test
    void naoCancelaDepoisQueOMotoristaAssumiu() {
        EncaminhamentoEntrega existente = EncaminhamentoEntrega.daIntegracao(companhia.getId(), empresa.getId(), bdoId, "GYNZZ12345",
                "Maria", "Rua A, 1", chave, java.time.Instant.now(), java.time.Instant.now(), TipoVoo.DOMESTICO);
        ReflectionTestUtils.setField(existente, "etapa", EtapaEntrega.A_CAMINHO);
        when(repository.findFirstByCompanhiaIdAndNumeroProcessoAndOrigemAndEtapaNot(
                companhia.getId(), "GYNZZ12345", OrigemEncaminhamento.INTEGRACAO, EtapaEntrega.CANCELADO)).thenReturn(Optional.of(existente));

        assertThatThrownBy(() -> service.cancelar("GYNZZ12345", chave)).isInstanceOf(ConflitoException.class);
        verify(bdoService, never()).removerCriadoPorCompanhia(any());
    }

    @Test
    void traduzAEtapaParaOsCodigosDoWorldTracer() {
        assertThat(ProcessoIntegracao.codigoWorldTracer(EtapaEntrega.A_CAMINHO)).isEqualTo("OF");
        assertThat(ProcessoIntegracao.codigoWorldTracer(EtapaEntrega.ENTREGUE)).isEqualTo("OD");
        assertThat(ProcessoIntegracao.codigoWorldTracer(EtapaEntrega.NAO_ENTREGUE)).isEqualTo("UN");
        assertThat(ProcessoIntegracao.codigoWorldTracer(EtapaEntrega.MOTORISTA_DESIGNADO)).isNull();
    }

    private EnvioProcessoIntegracao envio(String processo, String email) {
        return new EnvioProcessoIntegracao(empresa.getId(), processo, "Maria Silva", "Rua A, 1 - Goiania", null, email, null, null, null, null);
    }

    private static Tenant comId(Tenant tenant) {
        ReflectionTestUtils.setField(tenant, "id", UUID.randomUUID());
        return tenant;
    }
}
