package com.marillia.milebag.business.conferencia.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marillia.milebag.business.bdo.model.Bdo;
import com.marillia.milebag.business.bdo.service.BdoService;
import com.marillia.milebag.business.conferencia.model.ConferenciaEtiqueta;
import com.marillia.milebag.business.conferencia.model.ConferenciaEtiqueta.Avaliacao;
import com.marillia.milebag.business.conferencia.model.ConferenciaInformada;
import com.marillia.milebag.business.conferencia.model.ConferenciasDaEtapa;
import com.marillia.milebag.business.conferencia.model.EtiquetaDivergente;
import com.marillia.milebag.business.conferencia.model.MomentoConferencia;
import com.marillia.milebag.business.conferencia.model.MotivoConferencia;
import com.marillia.milebag.business.conferencia.model.OrigemConferencia;
import com.marillia.milebag.business.conferencia.model.ResultadoConferencia;
import com.marillia.milebag.business.conferencia.repository.ConferenciaEtiquetaRepository;
import com.marillia.milebag.business.conferencia.service.ComparadorEtiqueta.Comparacao;
import com.marillia.milebag.business.entrega.bagagemcarona.BagagemCarona;
import com.marillia.milebag.business.entrega.bagagemcarona.BagagemCaronaService;
import com.marillia.milebag.business.entrega.model.Entrega;
import com.marillia.milebag.business.tenant.service.UsuarioConsultaService;
import com.marillia.milebag.core.exception.RegraNegocioException;

/**
 * Grava a conferencia da etiqueta de cada mala junto com a retirada ou o comprovante (HU40, parte A). Etiqueta diferente
 * nao bloqueia: exige o motivo e avisa a empresa.
 */
@Service
public class ConferenciaEtiquetaService {

    private static final Logger log = LoggerFactory.getLogger(ConferenciaEtiquetaService.class);
    private static final TypeReference<List<ConferenciaInformada>> LISTA = new TypeReference<>() {
    };
    static final int MAXIMO_MALAS = 50;
    private static final int TAMANHO_LIDO = 20;
    private static final int TAMANHO_ESPERADO = 50;
    private static final int TAMANHO_COMPLEMENTO = 200;
    /** Motivos que so a API atribui. */
    private static final Set<MotivoConferencia> MOTIVOS_DO_SISTEMA = Set.of(
            MotivoConferencia.BDO_SEM_ETIQUETA, MotivoConferencia.COMPANHIA_CONFIRMADA, MotivoConferencia.NAO_INFORMADO);

    private final ConferenciaEtiquetaRepository repository;
    private final BdoService bdoService;
    private final BagagemCaronaService bagagemCaronaService;
    private final UsuarioConsultaService usuarioConsultaService;
    private final ApplicationEventPublisher eventos;
    private final ObjectMapper objectMapper;

    public ConferenciaEtiquetaService(
            ConferenciaEtiquetaRepository repository,
            BdoService bdoService,
            BagagemCaronaService bagagemCaronaService,
            UsuarioConsultaService usuarioConsultaService,
            ApplicationEventPublisher eventos,
            ObjectMapper objectMapper) {
        this.repository = repository;
        this.bdoService = bdoService;
        this.bagagemCaronaService = bagagemCaronaService;
        this.usuarioConsultaService = usuarioConsultaService;
        this.eventos = eventos;
        this.objectMapper = objectMapper;
    }

    /** O campo {@code conferencias} (JSON) do formulario da retirada e do comprovante. */
    public ConferenciasDaEtapa ler(String json) {
        if (json == null || json.isBlank()) {
            return ConferenciasDaEtapa.NENHUMA;
        }
        try {
            return new ConferenciasDaEtapa(objectMapper.readValue(json, LISTA), false);
        } catch (JsonProcessingException | NullPointerException e) {
            throw new RegraNegocioException("Conferencia das etiquetas em formato invalido.");
        }
    }

    @Transactional
    public void registrar(Entrega entrega, MomentoConferencia momento, UUID etapaId, UUID motoristaId, ConferenciasDaEtapa conferencias,
            Instant dataHora) {
        if (conferencias == null || conferencias.malas().isEmpty()) {
            return;
        }
        if (conferencias.malas().size() > MAXIMO_MALAS) {
            throw new RegraNegocioException("Conferencia com malas demais: o limite e " + MAXIMO_MALAS + ".");
        }
        Map<UUID, UUID> bdoPorCarona = new HashMap<>();
        if (conferencias.malas().stream().anyMatch(mala -> mala.caronaId() != null)) {
            for (BagagemCarona carona : bagagemCaronaService.listarPorEntrega(entrega.getId())) {
                bdoPorCarona.put(carona.getId(), carona.getBdoId());
            }
        }
        List<ConferenciaEtiqueta> registradas = new ArrayList<>();
        for (ConferenciaInformada mala : conferencias.malas()) {
            UUID bdoId = mala.caronaId() == null ? entrega.getBdoId() : bdoPorCarona.get(mala.caronaId());
            Bdo bdo = bdoId == null ? null : bdoService.buscarPorId(bdoId).orElse(null);
            if (bdo == null) {
                // A carona foi desvinculada depois que o motorista abriu a tela: a mala nao faz mais parte da entrega.
                log.warn("Conferencia de uma carona que nao esta mais na entrega {} - ignorada.", entrega.getId());
                continue;
            }
            Avaliacao avaliacao = avaliar(mala, ComparadorEtiqueta.etiquetas(bdo.getEtiquetaBagagem()), bdo.getQuantidadeMalas(),
                    conferencias.daFilaOffline());
            registradas.add(new ConferenciaEtiqueta(entrega.getId(), bdoId, motoristaId, momento, etapaId, avaliacao, dataHora));
        }
        repository.saveAll(registradas);
        avisarDivergencias(entrega, momento, motoristaId, registradas);
    }

    @Transactional(readOnly = true)
    public List<ConferenciaEtiqueta> listarPorEntrega(UUID entregaId) {
        return repository.findByEntregaIdOrderByDataHoraAsc(entregaId);
    }

    /** Selo "Etiqueta divergente" da tela Entregas - numa consulta so. */
    @Transactional(readOnly = true)
    public Set<UUID> entregasComDivergencia(Collection<UUID> entregaIds) {
        return entregaIds.isEmpty() ? Set.of() : Set.copyOf(repository.entregasComDivergencia(entregaIds));
    }

    private void avisarDivergencias(Entrega entrega, MomentoConferencia momento, UUID motoristaId, List<ConferenciaEtiqueta> registradas) {
        List<String> divergentes = registradas.stream()
                .filter(conferencia -> conferencia.getResultado() == ResultadoConferencia.DIVERGENTE)
                .map(ConferenciaEtiqueta::descricao)
                .toList();
        if (divergentes.isEmpty()) {
            return;
        }
        log.info("Entrega {}: {} etiqueta(s) divergente(s) na etapa {}.", entrega.getId(), divergentes.size(), momento);
        eventos.publishEvent(new EtiquetaDivergente(
                entrega.getId(),
                bdoService.buscarPorId(entrega.getBdoId()).map(Bdo::getNumero).orElse(null),
                usuarioConsultaService.nomeParaExibicao(motoristaId).orElse(null),
                momento, divergentes, usuarioConsultaService.emailsDosAdministradoresAtivos()));
    }

    /** RD26. {@code etiquetas}: as do BDO da mala; a que o app diz esperar so vale se estiver entre elas. */
    static Avaliacao avaliar(ConferenciaInformada mala, List<String> etiquetas, Integer quantidadeMalas, boolean daFilaOffline) {
        String lido = limitar(ComparadorEtiqueta.normalizar(mala.numeroLido()), TAMANHO_LIDO);
        String esperado = etiquetas.stream()
                .filter(etiqueta -> ComparadorEtiqueta.comparar(etiqueta, mala.numeroEsperado()) == Comparacao.IGUAL)
                .findFirst().orElse(null);
        if (lido.isEmpty()) {
            return new Avaliacao(limitar(esperado, TAMANHO_ESPERADO), null, OrigemConferencia.SEM_LEITURA, ResultadoConferencia.NAO_CONFERIDA,
                    motivo(mala, daFilaOffline), complemento(mala, daFilaOffline));
        }
        OrigemConferencia origem = mala.origem() == OrigemConferencia.CODIGO_BARRAS ? OrigemConferencia.CODIGO_BARRAS : OrigemConferencia.DIGITADO;
        List<String> candidatas = esperado == null ? etiquetas : List.of(esperado);
        for (String candidata : candidatas) {
            Comparacao comparacao = ComparadorEtiqueta.comparar(candidata, lido);
            if (comparacao == Comparacao.IGUAL || comparacao == Comparacao.SERIE_IGUAL && mala.companhiaConfirmada()) {
                return new Avaliacao(limitar(candidata, TAMANHO_ESPERADO), lido, origem, ResultadoConferencia.CONFERE,
                        comparacao == Comparacao.IGUAL ? null : MotivoConferencia.COMPANHIA_CONFIRMADA, null);
            }
        }
        boolean bdoNaoInforma = etiquetas.isEmpty() || quantidadeMalas != null && quantidadeMalas > etiquetas.size();
        if (esperado == null && bdoNaoInforma) {
            return new Avaliacao(null, lido, origem, ResultadoConferencia.NAO_CONFERIDA, MotivoConferencia.BDO_SEM_ETIQUETA, null);
        }
        String naTela = esperado != null ? esperado : String.join(", ", etiquetas);
        return new Avaliacao(limitar(naTela, TAMANHO_ESPERADO), lido, origem, ResultadoConferencia.DIVERGENTE,
                motivo(mala, daFilaOffline), complemento(mala, daFilaOffline));
    }

    private static MotivoConferencia motivo(ConferenciaInformada mala, boolean daFilaOffline) {
        if (mala.motivo() != null && !MOTIVOS_DO_SISTEMA.contains(mala.motivo())) {
            return mala.motivo();
        }
        if (daFilaOffline) {
            return MotivoConferencia.NAO_INFORMADO;
        }
        throw new RegraNegocioException("Informe o motivo da etiqueta diferente ou nao conferida.");
    }

    private static String complemento(ConferenciaInformada mala, boolean daFilaOffline) {
        String texto = mala.complemento() == null ? "" : mala.complemento().replaceAll("\\p{Cntrl}+", " ").trim();
        if (texto.isEmpty() && mala.motivo() == MotivoConferencia.OUTRO && !daFilaOffline) {
            throw new RegraNegocioException("Descreva o motivo da etiqueta diferente ou nao conferida.");
        }
        return texto.isEmpty() ? null : limitar(texto, TAMANHO_COMPLEMENTO);
    }

    private static String limitar(String texto, int maximo) {
        return texto == null || texto.length() <= maximo ? texto : texto.substring(0, maximo);
    }
}
