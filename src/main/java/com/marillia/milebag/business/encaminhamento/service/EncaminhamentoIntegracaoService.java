package com.marillia.milebag.business.encaminhamento.service;

import static com.marillia.milebag.business.encaminhamento.service.EncaminhamentoService.EMAIL;
import static com.marillia.milebag.business.encaminhamento.service.EncaminhamentoService.NUMERO_PROCESSO;
import static com.marillia.milebag.business.encaminhamento.service.EncaminhamentoService.TELEFONE;
import static com.marillia.milebag.business.encaminhamento.service.EncaminhamentoService.TOLERANCIA_RELOGIO;
import static com.marillia.milebag.business.encaminhamento.service.EncaminhamentoService.naEmpresa;
import static com.marillia.milebag.business.encaminhamento.service.EncaminhamentoService.obrigatorio;
import static com.marillia.milebag.business.encaminhamento.service.EncaminhamentoService.opcional;
import static com.marillia.milebag.business.encaminhamento.service.EncaminhamentoService.tipoVoo;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
import com.marillia.milebag.core.exception.RecursoNaoEncontradoException;
import com.marillia.milebag.core.exception.RegraNegocioException;

/**
 * V68: encaminhamento feito pelo sistema da companhia aerea, pela API de integracao, sem bagagem registrada no Milebag.
 * Segue as regras do encaminhamento pelo painel ({@link EncaminhamentoService}): so para empresa parceira, o BDO nasce
 * na empresa e a etapa e acompanhada pelos gatilhos do banco. Pressupoe a companhia em {@link TenantContext}.
 */
@Service
public class EncaminhamentoIntegracaoService {

    private static final Logger log = LoggerFactory.getLogger(EncaminhamentoIntegracaoService.class);
    private static final Pattern ETIQUETA = Pattern.compile("[A-Za-z0-9 ,/-]{3,60}");

    /** O resultado do envio: {@code criado} falso quando o processo ja tinha sido enviado (reenvio sem duplicar). */
    public record ResultadoEnvio(ProcessoIntegracao processo, boolean criado) {
    }

    /** Processo com etapa ainda nao avisada; {@code tentativas}: avisos que ja falharam desde a ultima mudanca. */
    public record AvisoPendente(ProcessoIntegracao processo, int tentativas) {
    }

    private final EncaminhamentoEntregaRepository repository;
    private final ParceriaEntregaService parceriaService;
    private final TenantRepository tenantRepository;
    private final BdoService bdoService;
    private final ApplicationEventPublisher eventos;

    public EncaminhamentoIntegracaoService(EncaminhamentoEntregaRepository repository, ParceriaEntregaService parceriaService,
            TenantRepository tenantRepository, BdoService bdoService, ApplicationEventPublisher eventos) {
        this.repository = repository;
        this.parceriaService = parceriaService;
        this.tenantRepository = tenantRepository;
        this.bdoService = bdoService;
        this.eventos = eventos;
    }

    @Transactional
    public ResultadoEnvio enviar(EnvioProcessoIntegracao envio, UUID chaveId) {
        if (envio == null) {
            throw new RegraNegocioException("Informe os dados do processo.");
        }
        UUID companhiaId = TenantContext.get();
        CamposExtraidosBdo lidos = envio.telex() == null || envio.telex().isBlank() ? null : bdoService.lerTexto(envio.telex());

        String processo = numeroProcesso(primeiro(envio.numeroProcesso(), lidos == null ? null : lidos.numero()));
        var existente = repository.findFirstByCompanhiaIdAndNumeroProcessoAndOrigemAndEtapaNot(
                companhiaId, processo, OrigemEncaminhamento.INTEGRACAO, EtapaEntrega.CANCELADO);
        if (existente.isPresent()) {
            return new ResultadoEnvio(processo(existente.get()), false);
        }

        String passageiro = obrigatorio(primeiro(envio.passageiroNome(), lidos == null ? null : lidos.passageiroNome()), 200,
                "o nome do passageiro");
        String endereco = obrigatorio(primeiro(envio.endereco(), lidos == null ? null : lidos.enderecoEntrega()), 300,
                "o endereco de entrega");
        semControle(passageiro, "O nome do passageiro");
        semControle(endereco, "O endereco");
        String telefone = opcional(primeiro(envio.telefone(), lidos == null ? null : lidos.telefonePassageiro()), TELEFONE,
                "Telefone invalido.");
        String email = opcional(primeiro(envio.email(), lidos == null ? null : lidos.emailPassageiro()), EMAIL, "E-mail invalido.");
        if (email != null && email.length() > 200) {
            throw new RegraNegocioException("E-mail invalido.");
        }
        String etiqueta = opcional(primeiro(envio.etiqueta(), lidos == null ? null : lidos.etiquetaBagagem()), ETIQUETA,
                "Etiqueta invalida: use so letras, digitos, espacos e virgulas (ate 60).");
        TipoVoo tipoVoo = tipoVoo(envio.tipoVoo());
        Instant agora = Instant.now();
        Instant processoAbertoEm = envio.processoAbertoEm() != null ? envio.processoAbertoEm() : agora;
        if (processoAbertoEm.isAfter(agora.plus(TOLERANCIA_RELOGIO))) {
            throw new RegraNegocioException("A abertura do processo nao pode ser no futuro.");
        }
        if (envio.empresaId() == null || !parceriaService.saoParceiras(companhiaId, envio.empresaId())) {
            throw new RegraNegocioException("Informe uma empresa de entrega parceira da sua companhia (empresaId).");
        }

        Tenant companhia = tenantRepository.findById(companhiaId).orElseThrow();
        Tenant empresa = tenantRepository.findById(envio.empresaId()).orElseThrow();
        String nomeCompanhia = companhia.getNome() + " (" + companhia.getCodigoIata() + ")";
        CamposExtraidosBdo campos = campos(lidos, processo, passageiro, endereco, nomeCompanhia, telefone, email, etiqueta);

        UUID bdoId = naEmpresa(empresa.getId(), () -> bdoService.criarPorCompanhia(campos));
        EncaminhamentoEntrega encaminhamento;
        try {
            encaminhamento = repository.saveAndFlush(EncaminhamentoEntrega.daIntegracao(
                    companhiaId, empresa.getId(), bdoId, processo, passageiro, endereco, chaveId, agora, processoAbertoEm, tipoVoo));
        } catch (DataIntegrityViolationException e) {
            // Dois envios do mesmo processo ao mesmo tempo: o indice unico da V68 segura o segundo, e o BDO dele volta junto.
            throw new ConflitoException("Este processo esta sendo enviado em outra chamada: consulte em instantes.");
        }
        log.info("Processo {} da companhia {} enviado pela integracao para {} (BDO {}).",
                processo, companhia.getCodigoIata(), empresa.getIdentificadorEmpresa(), bdoId);

        if (email != null) {
            // O aviso ao passageiro cita a etiqueta; sem ela, o numero do processo que o passageiro recebeu da companhia.
            String identificacao = etiqueta != null ? "etiqueta " + etiqueta : "processo " + processo;
            eventos.publishEvent(new BagagemEncaminhada(encaminhamento.getId(), email, passageiro, nomeCompanhia, empresa.getNome(), identificacao));
        }
        return new ResultadoEnvio(processo(encaminhamento, empresa.getNome()), true);
    }

    @Transactional(readOnly = true)
    public ProcessoIntegracao consultar(String numeroProcesso) {
        return processo(ultimo(numeroProcesso(numeroProcesso)));
    }

    /** So enquanto nenhum motorista assumiu, como no painel (RD23): o BDO sai da empresa. */
    @Transactional
    public ProcessoIntegracao cancelar(String numeroProcesso, UUID chaveId) {
        String processo = numeroProcesso(numeroProcesso);
        EncaminhamentoEntrega encaminhamento = repository.findFirstByCompanhiaIdAndNumeroProcessoAndOrigemAndEtapaNot(
                        TenantContext.get(), processo, OrigemEncaminhamento.INTEGRACAO, EtapaEntrega.CANCELADO)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Processo sem envio ativo."));
        if (encaminhamento.getEtapa() != EtapaEntrega.AGUARDANDO_MOTORISTA) {
            throw new ConflitoException("A entrega deste processo ja tem motorista: combine o cancelamento com a empresa de entrega.");
        }
        UUID bdoId = encaminhamento.getBdoId();
        if (bdoId != null) {
            naEmpresa(encaminhamento.getEmpresaId(), () -> {
                bdoService.removerCriadoPorCompanhia(bdoId);
                return null;
            });
        }
        encaminhamento.cancelar(chaveId, Instant.now());
        repository.save(encaminhamento);
        log.info("Processo {} cancelado pela integracao (BDO {}).", processo, bdoId);
        return processo(encaminhamento);
    }

    /** Processos com etapa ainda nao avisada ao sistema da companhia, de todas as companhias (agendador do aviso). */
    @Transactional(readOnly = true)
    public List<AvisoPendente> avisosPendentes(Instant agora, int maximoTentativas, int porCompanhia, int limite) {
        List<EncaminhamentoEntrega> pendentes = repository.avisosPendentes(agora, maximoTentativas, porCompanhia, limite);
        Map<UUID, String> nomes = tenantRepository.findAllById(pendentes.stream().map(EncaminhamentoEntrega::getEmpresaId).distinct().toList())
                .stream().collect(Collectors.toMap(Tenant::getId, Tenant::getNome, (a, b) -> a));
        return pendentes.stream().map(e -> new AvisoPendente(processo(e, nomes.get(e.getEmpresaId())), e.getAvisoTentativas())).toList();
    }

    /** Se a etapa mudou de novo enquanto o aviso ia, o proximo ciclo avisa a nova (etapa_avisada continua diferente). */
    @Transactional
    public void avisoEntregue(UUID encaminhamentoId, EtapaEntrega enviada) {
        repository.registrarAvisoEntregue(encaminhamentoId, enviada.name());
    }

    /** Conta a tentativa do aviso que falhou e adia os outros avisos vencidos da mesma companhia para o mesmo horario. */
    @Transactional
    public void avisoFalhou(UUID encaminhamentoId, UUID companhiaId, Instant proximaTentativa) {
        repository.registrarAvisoFalhou(encaminhamentoId, proximaTentativa);
        repository.adiarAvisosDaCompanhia(companhiaId, proximaTentativa);
    }

    private EncaminhamentoEntrega ultimo(String processo) {
        return repository.findFirstByCompanhiaIdAndNumeroProcessoAndOrigemOrderByEncaminhadoEmDesc(
                        TenantContext.get(), processo, OrigemEncaminhamento.INTEGRACAO)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Processo nao encontrado."));
    }

    private ProcessoIntegracao processo(EncaminhamentoEntrega e) {
        return processo(e, tenantRepository.findById(e.getEmpresaId()).map(Tenant::getNome).orElse(null));
    }

    private static ProcessoIntegracao processo(EncaminhamentoEntrega e, String empresaNome) {
        return new ProcessoIntegracao(e.getId(), e.getCompanhiaId(), e.getNumeroProcesso(), e.getEmpresaId(), empresaNome, e.getEtapa(),
                ProcessoIntegracao.codigoWorldTracer(e.getEtapa()), e.getEncaminhadoEm(), e.getColetadoEm(), e.getEntregueEm(),
                e.getNaoEntregueEm(), e.getCanceladoEm());
    }

    private static String numeroProcesso(String valor) {
        String processo = obrigatorio(valor, 30, "o numero do processo").replaceAll("\\s", "").toUpperCase(Locale.ROOT);
        if (!NUMERO_PROCESSO.matcher(processo).matches()) {
            throw new RegraNegocioException("Numero do processo invalido: use so letras e digitos, como no WorldTracer (ex.: GRUZZ12345).");
        }
        return processo;
    }

    /** Os campos lidos do telex completam o BDO (cidade, UF, CEP, voo...); os validados aqui valem sobre eles. */
    private static CamposExtraidosBdo campos(CamposExtraidosBdo lidos, String processo, String passageiro, String endereco,
            String companhia, String telefone, String email, String etiqueta) {
        if (lidos == null) {
            return new CamposExtraidosBdo(processo, passageiro, endereco, companhia, telefone, email, etiqueta);
        }
        return new CamposExtraidosBdo(processo, passageiro, endereco, companhia, telefone, email, etiqueta, lidos.tipoProcesso(),
                lidos.cidade(), lidos.uf(), lidos.cep(), lidos.instrucoesEntrega(), lidos.aeroportoRetirada(), lidos.vooChegada(),
                lidos.dataEntregaPrevista(), lidos.quantidadeMalas(), lidos.coresBagagem(), lidos.valorInformado());
    }

    /** O nome e o endereco vao para o e-mail do passageiro: sem quebra de linha nem caractere de controle. */
    private static void semControle(String valor, String campo) {
        if (valor.chars().anyMatch(Character::isISOControl)) {
            throw new RegraNegocioException(campo + " nao pode ter quebra de linha nem caractere de controle.");
        }
    }

    private static String primeiro(String informado, String lido) {
        return informado != null && !informado.isBlank() ? informado : lido;
    }
}
