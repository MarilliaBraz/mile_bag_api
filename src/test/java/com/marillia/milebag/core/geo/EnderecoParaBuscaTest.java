package com.marillia.milebag.core.geo;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Endereco do BDO preparado para o mapa: o Nominatim nao acha o padrao goiano com quadra, lote, casa e condominio
 * (6 de 10 BDOs reais da homologacao em 29/11/2026), mas acha a mesma rua so com rua, bairro e cidade.
 */
class EnderecoParaBuscaTest {

    @Test
    void separaLogradouroCidadeUfECepDoEnderecoDoBdo() {
        EnderecoParaBusca endereco = EnderecoParaBusca.de("rua 20 qd k lt 25 vila morais, Goiânia - GO, 74620-230");

        assertThat(endereco.logradouro()).isEqualTo("rua 20 qd k lt 25 vila morais");
        assertThat(endereco.cidade()).contains("Goiânia");
        assertThat(endereco.uf()).contains("GO");
        assertThat(endereco.cep()).contains("74620230");
    }

    @Test
    void tiraQuadraELoteDoTextoParaOMapa() {
        assertThat(EnderecoParaBusca.de("rua 20 qd k lt 25 vila morais, Goiânia - GO, 74620-230").textoLimpo())
                .isEqualTo("Rua 20 Vila Morais, Goiânia, GO");
    }

    @Test
    void tiraNumeroCasaECondominioEExpandeAbreviacoes() {
        assertThat(EnderecoParaBusca.de("RUA GB 8 N115 CASA 21 COND PARQUE IPE  JD GUANABARA 2, Goiânia - GO, 74680-770")
                        .textoLimpo())
                .isEqualTo("Rua Gb 8 Parque Ipe Jardim Guanabara 2, Goiânia, GO");
        assertThat(EnderecoParaBusca.de("RUA 1 N447 JD ESMERALDA, GOIANIA - GO, 72980-250").textoLimpo())
                // A cidade fica como foi escrita: o mapa nao diferencia maiuscula de minuscula.
                .isEqualTo("Rua 1 Jardim Esmeralda, GOIANIA, GO");
    }

    @Test
    void tiraApartamentoBlocoELoteEscritosPorExtenso() {
        assertThat(EnderecoParaBusca.de("Av. T-63 Quadra 10 Lote 5 Apto 302 Bloco B St Bueno, Goiânia - GO").textoLimpo())
                .isEqualTo("Avenida T-63 Setor Bueno, Goiânia, GO");
    }

    @Test
    void numeroDepoisDaVirgulaSaiDoTextoLimpo() {
        assertThat(EnderecoParaBusca.de("Rua Carona XOSALOMK, 52, Goiânia - GO, 74000-100").textoLimpo())
                .isEqualTo("Rua Carona Xosalomk, Goiânia, GO");
    }

    @Test
    void enderecoSemCidadeNemCepFicaSoComOLogradouroLimpo() {
        EnderecoParaBusca endereco = EnderecoParaBusca.de("RUA 1 APARECIDA DE GOIANIA, 74915-380");

        assertThat(endereco.cidade()).isEmpty();
        assertThat(endereco.cep()).contains("74915380");
        assertThat(endereco.textoLimpo()).isEqualTo("Rua 1 Aparecida De Goiania");
    }

    @Test
    void cidadeDoCepConfereIgnorandoAcentoEMaiuscula() {
        EnderecoParaBusca endereco = EnderecoParaBusca.de("RUA 1 N447 JD ESMERALDA, GOIANIA - GO, 72980-250");

        assertThat(endereco.mesmaCidade("Goiânia")).isTrue();
        // O CEP 72980-250 e de Pirenopolis: o endereco do CEP nao serve para buscar esta entrega.
        assertThat(endereco.mesmaCidade("Pirenópolis")).isFalse();
    }

    @Test
    void semCidadeNoEnderecoNaoDaParaConferirOCep() {
        assertThat(EnderecoParaBusca.de("RUA 1, 74915-380").mesmaCidade("Aparecida de Goiânia")).isFalse();
    }

    @Test
    void nomeDeRuaParecidoComParteDoImovelFica() {
        assertThat(EnderecoParaBusca.de("Rua Casa Verde 10, São Paulo - SP").textoLimpo()).isEqualTo("Rua Casa Verde 10, São Paulo, SP");
        assertThat(EnderecoParaBusca.de("Rua N 12, Goiânia - GO").textoLimpo()).isEqualTo("Rua N 12, Goiânia, GO");
        assertThat(EnderecoParaBusca.de("Rua Q Casa 3, Goiânia - GO").textoLimpo()).isEqualTo("Rua Q, Goiânia, GO");
    }

    @Test
    void abreviacaoSoViraPalavraNoLugarDela() {
        // "R" e "St" no nome da rua (logo depois do tipo do logradouro) ficam como estao.
        assertThat(EnderecoParaBusca.de("Rua R 5, Goiânia - GO").textoLimpo()).isEqualTo("Rua R 5, Goiânia, GO");
        assertThat(EnderecoParaBusca.de("Rua St Antonio, Goiânia - GO").textoLimpo()).isEqualTo("Rua St Antonio, Goiânia, GO");
        assertThat(EnderecoParaBusca.de("R. das Flores Jd America, Goiânia - GO").textoLimpo())
                .isEqualTo("Rua Das Flores Jardim America, Goiânia, GO");
    }

    @Test
    void trechoComQuadraELoteNaoViraCidade() {
        EnderecoParaBusca endereco = EnderecoParaBusca.de("Rua 20, Qd K Lt 25");

        assertThat(endereco.cidade()).isEmpty();
        assertThat(endereco.textoLimpo()).isEqualTo("Rua 20");
    }

    @Test
    void enderecoVazioNaoQuebra() {
        assertThat(EnderecoParaBusca.de(null).textoLimpo()).isEmpty();
        assertThat(EnderecoParaBusca.de("  ").cep()).isEmpty();
    }
}
