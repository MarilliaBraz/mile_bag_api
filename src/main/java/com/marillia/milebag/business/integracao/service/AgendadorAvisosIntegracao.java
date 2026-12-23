package com.marillia.milebag.business.integracao.service;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.marillia.milebag.business.encaminhamento.service.EncaminhamentoIntegracaoService;
import com.marillia.milebag.business.encaminhamento.service.EncaminhamentoIntegracaoService.AvisoPendente;
import com.marillia.milebag.business.integracao.model.WebhookCompanhia;

/**
 * V68: de tempos em tempos, avisa o sistema de cada companhia dos processos cuja etapa mudou (a etapa e mantida pelos
 * gatilhos do banco). Falhou, tenta de novo com espera crescente (1, 2, 4... minutos, ate 6 horas) por ate
 * {@link #MAXIMO_TENTATIVAS} vezes; uma nova mudanca de etapa recomeca as tentativas. O aviso pode chegar repetido:
 * o sistema da companhia deve tratar pelo numero do processo e pela etapa.
 */
@Component
public class AgendadorAvisosIntegracao {

    private static final Logger log = LoggerFactory.getLogger(AgendadorAvisosIntegracao.class);
    static final int MAXIMO_TENTATIVAS = 10;
    static final int LOTE = 50;
    static final int POR_COMPANHIA = 10;
    private static final Duration ESPERA_MAXIMA = Duration.ofHours(6);
    /** Tempo maximo de um ciclo; o que sobrar vai no proximo. */
    private static final Duration DURACAO_MAXIMA_CICLO = Duration.ofMinutes(2);

    private final EncaminhamentoIntegracaoService encaminhamentos;
    private final WebhookCompanhiaService webhooks;
    private final EnviadorAvisoIntegracao enviador;
    private final boolean habilitado;

    public AgendadorAvisosIntegracao(EncaminhamentoIntegracaoService encaminhamentos, WebhookCompanhiaService webhooks,
            EnviadorAvisoIntegracao enviador, @Value("${milebag.integracao.aviso.habilitado:true}") boolean habilitado) {
        this.encaminhamentos = encaminhamentos;
        this.webhooks = webhooks;
        this.enviador = enviador;
        this.habilitado = habilitado;
    }

    @Scheduled(fixedDelayString = "${milebag.integracao.aviso.intervalo-ms:30000}", initialDelayString = "${milebag.integracao.aviso.intervalo-ms:30000}")
    public void avisar() {
        if (!habilitado) {
            return;
        }
        Instant agora = Instant.now();
        List<AvisoPendente> pendentes = encaminhamentos.avisosPendentes(agora, MAXIMO_TENTATIVAS, POR_COMPANHIA, LOTE);
        Map<UUID, Optional<WebhookCompanhia>> porCompanhia = new HashMap<>();
        // Companhia cujo endereco falhou neste ciclo: os outros avisos dela esperam o proximo, sem atrasar as demais.
        Set<UUID> comFalha = new HashSet<>();
        Instant limiteCiclo = agora.plus(DURACAO_MAXIMA_CICLO);
        for (AvisoPendente pendente : pendentes) {
            if (Instant.now().isAfter(limiteCiclo)) {
                break;
            }
            var processo = pendente.processo();
            if (comFalha.contains(processo.companhiaId())) {
                continue;
            }
            Optional<WebhookCompanhia> webhook = porCompanhia.computeIfAbsent(processo.companhiaId(), webhooks::daCompanhia);
            if (webhook.isEmpty()) {
                continue;
            }
            boolean entregue;
            try {
                entregue = enviador.enviar(webhook.get(), processo);
            } catch (RuntimeException e) {
                log.error("Erro ao avisar o processo {}.", processo.numeroProcesso(), e);
                entregue = false;
            }
            if (entregue) {
                encaminhamentos.avisoEntregue(processo.id(), processo.etapa());
            } else {
                comFalha.add(processo.companhiaId());
                falhou(pendente, agora);
            }
        }
    }

    private void falhou(AvisoPendente pendente, Instant agora) {
        int tentativa = pendente.tentativas() + 1;
        encaminhamentos.avisoFalhou(pendente.processo().id(), pendente.processo().companhiaId(), agora.plus(espera(tentativa)));
        if (tentativa >= MAXIMO_TENTATIVAS) {
            log.warn("Aviso do processo {} desistido apos {} tentativas; a companhia ainda pode consultar a situacao.",
                    pendente.processo().numeroProcesso(), tentativa);
        }
    }

    static Duration espera(int tentativa) {
        Duration espera = Duration.ofMinutes(1L << Math.min(tentativa - 1, 9));
        return espera.compareTo(ESPERA_MAXIMA) > 0 ? ESPERA_MAXIMA : espera;
    }
}
