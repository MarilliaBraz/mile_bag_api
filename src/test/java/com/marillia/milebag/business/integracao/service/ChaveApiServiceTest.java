package com.marillia.milebag.business.integracao.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.marillia.milebag.business.integracao.model.ChaveApiCompanhia;
import com.marillia.milebag.business.integracao.repository.ChaveApiCompanhiaRepository;
import com.marillia.milebag.business.tenant.model.Tenant;
import com.marillia.milebag.business.tenant.repository.TenantRepository;
import com.marillia.milebag.core.config.security.AutenticadorChaveApi;
import com.marillia.milebag.core.config.security.Papeis;
import com.marillia.milebag.core.exception.RegraNegocioException;

@ExtendWith(MockitoExtension.class)
class ChaveApiServiceTest {

    @Mock
    private ChaveApiCompanhiaRepository repository;
    @Mock
    private TenantRepository tenantRepository;

    private ChaveApiService service;
    private final Tenant companhia = comId(Tenant.companhiaAerea("exemplo", "Linhas Aereas Exemplo", "ZZ"));
    private final UUID admin = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new ChaveApiService(repository, tenantRepository, new LimitadorChamadasIntegracao());
        lenient().when(repository.save(any(ChaveApiCompanhia.class))).thenAnswer(i -> i.getArgument(0));
        lenient().when(repository.findByPrefixo(anyString())).thenReturn(Optional.empty());
        lenient().when(tenantRepository.findById(companhia.getId())).thenReturn(Optional.of(companhia));
    }

    @Test
    void criaChaveGuardandoSoOResumoEAutenticaComEla() {
        var criada = service.criar(companhia.getId(), "WorldTracer", admin);
        String prefixo = criada.chave().substring(4, 12);
        ChaveApiCompanhia gravada = gravada(criada.chave());
        assertThat(gravada.getResumo()).isNotEqualTo(criada.chave()).hasSize(64);
        when(repository.findByPrefixo(prefixo)).thenReturn(Optional.of(gravada));

        var resultado = service.autenticar(criada.chave(), "203.0.113.10");

        assertThat(resultado).isInstanceOf(AutenticadorChaveApi.Autenticada.class);
        var usuario = ((AutenticadorChaveApi.Autenticada) resultado).usuario();
        assertThat(usuario.tenantId()).isEqualTo(companhia.getId());
        assertThat(usuario.papel()).isEqualTo(Papeis.INTEGRACAO_COMPANHIA);
        assertThat(usuario.userId()).isEqualTo(gravada.getId());
    }

    @Test
    void recusaChaveRevogadaOuComSegredoErrado() {
        var criada = service.criar(companhia.getId(), "WorldTracer", admin);
        ChaveApiCompanhia gravada = gravada(criada.chave());
        when(repository.findByPrefixo(gravada.getPrefixo())).thenReturn(Optional.of(gravada));
        String errada = criada.chave().substring(0, criada.chave().length() - 1) + (criada.chave().endsWith("A") ? "B" : "A");

        assertThat(service.autenticar(errada, "203.0.113.10")).isInstanceOf(AutenticadorChaveApi.Invalida.class);

        gravada.revogar(admin, Instant.now());
        assertThat(service.autenticar(criada.chave(), "203.0.113.10")).isInstanceOf(AutenticadorChaveApi.Invalida.class);
    }

    @Test
    void bloqueiaOIpDepoisDeMuitasChavesErradas() {
        for (int i = 0; i < LimitadorChamadasIntegracao.FALHAS_POR_IP; i++) {
            service.autenticar("mbk_qualquer", "203.0.113.20");
        }

        assertThat(service.autenticar("mbk_qualquer", "203.0.113.20")).isInstanceOf(AutenticadorChaveApi.LimiteExcedido.class);
        assertThat(service.autenticar("mbk_qualquer", "203.0.113.21")).isInstanceOf(AutenticadorChaveApi.Invalida.class);
    }

    @Test
    void limitaAsChamadasPorMinutoDeCadaChave() {
        var criada = service.criar(companhia.getId(), "WorldTracer", admin);
        ChaveApiCompanhia gravada = gravada(criada.chave());
        when(repository.findByPrefixo(gravada.getPrefixo())).thenReturn(Optional.of(gravada));
        for (int i = 0; i < LimitadorChamadasIntegracao.CHAMADAS_POR_MINUTO; i++) {
            assertThat(service.autenticar(criada.chave(), "203.0.113.30")).isInstanceOf(AutenticadorChaveApi.Autenticada.class);
        }

        assertThat(service.autenticar(criada.chave(), "203.0.113.30")).isInstanceOf(AutenticadorChaveApi.LimiteExcedido.class);
    }

    @Test
    void naoPassaDoMaximoDeChavesAtivas() {
        when(repository.countByCompanhiaIdAndRevogadaEmIsNull(companhia.getId())).thenReturn((long) ChaveApiService.MAXIMO_CHAVES_ATIVAS);

        assertThatThrownBy(() -> service.criar(companhia.getId(), "Outra", admin)).isInstanceOf(RegraNegocioException.class);
    }

    private ChaveApiCompanhia gravada(String chave) {
        String prefixo = chave.substring(4, 12);
        return new ChaveApiCompanhia(companhia.getId(), "WorldTracer", prefixo, ChaveApiService.resumo(chave), admin, Instant.now());
    }

    private static Tenant comId(Tenant tenant) {
        ReflectionTestUtils.setField(tenant, "id", UUID.randomUUID());
        return tenant;
    }
}
