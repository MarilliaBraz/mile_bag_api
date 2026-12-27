package com.marillia.milebag.business.rastreabilidade.model;

import java.time.Instant;

/**
 * Um acontecimento na vida da mala, para a linha do tempo da empresa (V46). {@code descricao} resume o fato (motivo,
 * quem recebeu); {@code detalhe} traz o texto livre que o motorista escreveu, quando houver. Em {@code CANCELADO}
 * (V47), {@code motoristaNome} e quem cancelou pela empresa e {@code detalhe} o complemento dela.
 */
public record EventoRastreabilidade(
        TipoEventoRastreabilidade tipo,
        Instant dataHora,
        String motoristaNome,
        String descricao,
        String detalhe) {

    public enum TipoEventoRastreabilidade {
        BDO_RECEBIDO,
        /** V48: retirada da bagagem no aeroporto; {@code detalhe} e a observacao das avarias. */
        BAGAGEM_RETIRADA,
        VIAGEM_INICIADA,
        OCORRENCIA,
        DISPENSA_SEM_BAGAGEM,
        DISPENSA_COM_BAGAGEM,
        ENTREGUE,
        CANCELADO,
        /** V50: segunda via do BDO enviada por e-mail; {@code descricao} e o endereco de destino. */
        SEGUNDA_VIA_ENVIADA,
        /** V51: correcao de etapa; {@code descricao} e a etapa (FOTO_PORTA...), {@code detalhe} o motivo, antes e depois. */
        CORRECAO,
        /** V52: a empresa trocou a base do BDO; {@code descricao} "GYN -> BSB", {@code detalhe} o motivo. */
        BASE_ALTERADA,
        /** V59: a empresa corrigiu os dados do passageiro; {@code descricao} "Endereco: antes -> depois; ...", {@code detalhe} o motivo. */
        DADOS_ALTERADOS,
        /** HU40: etiqueta de uma mala conferida; {@code descricao} "RETIRADA_CONFERE", {@code detalhe} os numeros e o motivo. */
        ETIQUETA_CONFERIDA
    }
}
