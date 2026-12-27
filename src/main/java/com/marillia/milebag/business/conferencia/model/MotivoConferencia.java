package com.marillia.milebag.business.conferencia.model;

/** Por que a etiqueta nao conferiu ou nao foi conferida (HU40); {@code texto} e o que a empresa le. */
public enum MotivoConferencia {
    /** Mala atrasada que viajou com etiqueta de reenvio (rush): o numero e outro. */
    ETIQUETA_REENVIO("mala com etiqueta de reenvio (rush)"),
    BDO_COM_NUMERO_ERRADO("número errado no BDO"),
    SEM_ETIQUETA("mala sem etiqueta"),
    ETIQUETA_ILEGIVEL("etiqueta ilegível"),
    /** O BDO nao informa a etiqueta desta mala: nao ha com o que comparar. */
    BDO_SEM_ETIQUETA("o BDO não informa a etiqueta desta mala"),
    /** LA123456 contra 10 digitos: a serie e igual e o motorista confirmou a companhia impressa. */
    COMPANHIA_CONFIRMADA("série igual, companhia confirmada pelo motorista"),
    OUTRO("outro"),
    /** So da fila offline: o registro ja aconteceu e nao pode ser recusado. */
    NAO_INFORMADO("motivo não informado");

    private final String texto;

    MotivoConferencia(String texto) {
        this.texto = texto;
    }

    public String texto() {
        return texto;
    }
}
