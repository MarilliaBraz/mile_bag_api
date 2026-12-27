package com.marillia.milebag.business.conferencia.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.marillia.milebag.business.conferencia.service.ComparadorEtiqueta.Comparacao;

class ComparadorEtiquetaTest {

    @ParameterizedTest
    @CsvSource({
            "0957123456, 0957123456, IGUAL",
            "la 123-456, LA123456, IGUAL",
            "SID-GYN-2026-000001, SIDGYN2026000001, IGUAL",
            "LA123456, 0957123456, SERIE_IGUAL",
            "0957123456, G3123456, SERIE_IGUAL",
            "0957123456, 0957123457, DIFERENTE",
            // Mesma serie, emissor diferente: as duas tem 10 digitos, entao precisam ser iguais.
            "0957123456, 0127123456, DIFERENTE",
            "LA123456, G3123456, DIFERENTE",
            "LA123456, 0957999999, DIFERENTE"})
    void compara(String esperado, String lido, Comparacao resultado) {
        assertThat(ComparadorEtiqueta.comparar(esperado, lido)).isEqualTo(resultado);
    }

    @Test
    void vazioNuncaConfere() {
        assertThat(ComparadorEtiqueta.comparar(null, "")).isEqualTo(Comparacao.DIFERENTE);
    }

    @Test
    void separaAsEtiquetasDoBdo() {
        assertThat(ComparadorEtiqueta.etiquetas("LA123456, LA123457 ,, ")).containsExactly("LA123456", "LA123457");
        assertThat(ComparadorEtiqueta.etiquetas(null)).isEmpty();
    }
}
