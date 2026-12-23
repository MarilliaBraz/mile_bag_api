package com.marillia.milebag.business.integracao.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * V68: limite de chamadas da API de integracao, em memoria (uma instancia da API por ambiente, como o limite do
 * login). Por chave: {@link #CHAMADAS_POR_MINUTO} em cada janela de um minuto. Por IP: {@link #FALHAS_POR_IP} chaves
 * erradas bloqueiam o IP por {@link #BLOQUEIO_IP}, contra quem tenta adivinhar chaves.
 */
@Component
public class LimitadorChamadasIntegracao {

    static final int CHAMADAS_POR_MINUTO = 120;
    static final int FALHAS_POR_IP = 50;
    static final int ENVIOS_POR_HORA = 300;
    static final Duration HORA = Duration.ofHours(1);
    static final Duration JANELA = Duration.ofMinutes(1);
    static final Duration BLOQUEIO_IP = Duration.ofMinutes(15);
    static final int LIMITE_ENTRADAS = 10_000;

    private record Janela(Instant inicio, int contagem) {
    }

    private final Map<String, Janela> porChave = new ConcurrentHashMap<>();
    private final Map<String, Janela> falhasPorIp = new ConcurrentHashMap<>();
    private final Map<String, Janela> enviosPorCompanhia = new ConcurrentHashMap<>();
    private final Clock relogio;

    public LimitadorChamadasIntegracao() {
        this(Clock.systemUTC());
    }

    LimitadorChamadasIntegracao(Clock relogio) {
        this.relogio = relogio;
    }

    /** @return segundos ate liberar, ou 0 se a chamada pode seguir (e ja foi contada). */
    public long registrarChamada(String prefixoChave) {
        Instant agora = relogio.instant();
        limpar(porChave, agora, JANELA);
        Janela janela = porChave.compute(prefixoChave, (k, atual) ->
                atual == null || !agora.isBefore(atual.inicio().plus(JANELA)) ? new Janela(agora, 1) : new Janela(atual.inicio(), atual.contagem() + 1));
        return janela.contagem() > CHAMADAS_POR_MINUTO ? segundosAte(agora, janela.inicio().plus(JANELA)) : 0;
    }

    /** @return segundos ate o IP ser liberado, ou 0 se nao esta bloqueado. IP nulo nao e limitado. */
    public long ipBloqueado(String ip) {
        if (ip == null) {
            return 0;
        }
        Instant agora = relogio.instant();
        Janela falhas = falhasPorIp.get(ip);
        if (falhas == null || falhas.contagem() < FALHAS_POR_IP) {
            return 0;
        }
        Instant liberaEm = falhas.inicio().plus(BLOQUEIO_IP);
        return agora.isBefore(liberaEm) ? segundosAte(agora, liberaEm) : 0;
    }

    public void registrarFalha(String ip) {
        if (ip == null) {
            return;
        }
        Instant agora = relogio.instant();
        limpar(falhasPorIp, agora, BLOQUEIO_IP);
        // A janela de falhas recomeca depois do bloqueio; a ultima falha marca o inicio do bloqueio.
        falhasPorIp.compute(ip, (k, atual) -> atual == null || !agora.isBefore(atual.inicio().plus(BLOQUEIO_IP))
                ? new Janela(agora, 1) : new Janela(agora, atual.contagem() + 1));
    }

    /**
     * Envios de processo por companhia em cada hora: cada envio novo cria um BDO na parceira e pode mandar e-mail ao
     * passageiro, entao uma chave vazada nao pode virar canal de spam. @return segundos ate liberar, ou 0.
     */
    public long registrarEnvio(String companhia) {
        Instant agora = relogio.instant();
        limpar(enviosPorCompanhia, agora, HORA);
        Janela janela = enviosPorCompanhia.compute(companhia, (k, atual) ->
                atual == null || !agora.isBefore(atual.inicio().plus(HORA)) ? new Janela(agora, 1) : new Janela(atual.inicio(), atual.contagem() + 1));
        return janela.contagem() > ENVIOS_POR_HORA ? segundosAte(agora, janela.inicio().plus(HORA)) : 0;
    }

    /** Passou do limite: tira as vencidas e, se ainda assim estiver cheio (muitos IPs distintos), esvazia. */
    private static void limpar(Map<String, Janela> mapa, Instant agora, Duration validade) {
        if (mapa.size() > LIMITE_ENTRADAS) {
            mapa.values().removeIf(j -> !agora.isBefore(j.inicio().plus(validade)));
            if (mapa.size() > LIMITE_ENTRADAS) {
                mapa.clear();
            }
        }
    }

    private static long segundosAte(Instant agora, Instant fim) {
        return Math.max(1, Duration.between(agora, fim).toSeconds() + 1);
    }
}
