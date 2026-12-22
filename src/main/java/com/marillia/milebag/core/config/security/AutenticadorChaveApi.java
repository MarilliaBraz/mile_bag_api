package com.marillia.milebag.core.config.security;

/**
 * V68: confere a chave de API que o sistema da companhia aerea apresenta nas rotas de integracao. Implementado no
 * dominio dono das chaves ({@code business.integracao}); o filtro so conhece esta interface, como em
 * {@link SessaoValidador}.
 */
public interface AutenticadorChaveApi {

    /** Resultado da conferencia: a chave valida vira um usuario com o papel de integracao e a companhia como tenant. */
    sealed interface Resultado {
    }

    record Autenticada(AuthenticatedUser usuario) implements Resultado {
    }

    record Invalida() implements Resultado {
    }

    /** Chamadas demais da mesma chave, ou chaves erradas demais do mesmo IP. */
    record LimiteExcedido(long segundosParaTentarDeNovo) implements Resultado {
    }

    Resultado autenticar(String chave, String ip);
}
