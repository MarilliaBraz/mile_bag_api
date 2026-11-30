package com.marillia.milebag.core.geo;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Endereco de entrega do BDO preparado para a busca no mapa.
 *
 * <p>O BDO traz o endereco como o passageiro escreveu ("rua 20 qd k lt 25 vila morais, Goiania - GO, 74620-230"). O
 * Nominatim nao acha esse padrao - quadra, lote, casa, condominio e numero colado -, mas acha a mesma rua so com rua,
 * bairro e cidade ({@link #textoLimpo()}). O CEP separado ({@link #cep()}) permite buscar o endereco oficial dos
 * Correios, desde que ele seja da mesma cidade ({@link #mesmaCidade(String)}): CEP digitado errado levaria o
 * motorista para outra cidade.</p>
 */
public record EnderecoParaBusca(String logradouro, Optional<String> cidade, Optional<String> uf, Optional<String> cep) {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
    private static final Pattern CEP = Pattern.compile("\\b(\\d{5})-?(\\d{3})\\b");
    private static final Pattern CIDADE_UF = Pattern.compile("^(.+?)\\s*[-/]\\s*([A-Za-z]{2})$");
    private static final Pattern SO_NUMERO = Pattern.compile("^(?:n[º°o.]?\\s*)?\\d+[a-z]?$|^s/?n$", FLAGS);

    /**
     * Partes que identificam o imovel dentro da rua: ajudam o motorista na porta, mas o mapa nao as conhece. O valor
     * de quadra e lote e curto ("qd K", "lt 25"); o de casa, apartamento, bloco e sala e numero ou letra unica, para
     * nao apagar nome de rua ("Rua Casa Verde"). Sem "q", "l" e "n" soltos: Goiania tem ruas de uma letra ("Rua L",
     * "Rua N 12"), que nao podem sumir do endereco.
     */
    private static final List<Pattern> PARTES_DO_IMOVEL = List.of(
            termoComValor("qd|quadra", "[\\p{L}\\d-]{1,5}"),
            termoComValor("lt|lote", "[\\p{L}\\d-]{1,5}"),
            termoComValor("cs|casa|apto|apt|ap|apartamento|bl|bloco|sala", "(?:\\d+[a-z]?|\\p{L})"),
            Pattern.compile("(?<![\\p{L}\\d])(?:n[º°.]\\s*|n(?=\\d)|no\\.?\\s*|num\\.?\\s*|numero\\s*|número\\s*)\\d+[a-z]?(?![\\p{L}\\d])",
                    FLAGS),
            Pattern.compile("\\bs/n\\b", FLAGS),
            Pattern.compile("(?<![\\p{L}\\d])(?:cond|condominio|condomínio)\\b\\.?", FLAGS));

    /** Tipo do logradouro: so por extenso na primeira palavra do trecho ("R. 20", nao o "R" de "Rua R 5"). */
    private static final Map<String, String> TIPOS_DE_LOGRADOURO = Map.of(
            "r", "Rua", "av", "Avenida", "al", "Alameda", "tv", "Travessa", "rod", "Rodovia", "pc", "Praça", "pça", "Praça");

    /** Tipo do bairro: por extenso em qualquer lugar, menos logo depois do tipo do logradouro ("Rua St Antonio"). */
    private static final Map<String, String> TIPOS_DE_BAIRRO = Map.of(
            "jd", "Jardim", "st", "Setor", "pq", "Parque", "vl", "Vila", "res", "Residencial", "cj", "Conjunto", "conj", "Conjunto");

    private static Pattern termoComValor(String termos, String valor) {
        return Pattern.compile("(?<![\\p{L}\\d])(?:" + termos + ")\\b\\.?\\s*" + valor + "(?![\\p{L}\\d])", FLAGS);
    }

    public static EnderecoParaBusca de(String endereco) {
        if (endereco == null || endereco.isBlank()) {
            return new EnderecoParaBusca("", Optional.empty(), Optional.empty(), Optional.empty());
        }
        Matcher cep = CEP.matcher(endereco);
        Optional<String> cepEncontrado = cep.find() ? Optional.of(cep.group(1) + cep.group(2)) : Optional.empty();

        List<String> partesDoLogradouro = new ArrayList<>();
        Optional<String> cidade = Optional.empty();
        Optional<String> uf = Optional.empty();
        String[] segmentos = CEP.matcher(endereco).replaceAll("").split(",");
        for (int i = 0; i < segmentos.length; i++) {
            String segmento = segmentos[i].strip();
            if (segmento.isEmpty() || (i > 0 && SO_NUMERO.matcher(segmento).matches())) {
                continue;
            }
            Matcher cidadeUf = CIDADE_UF.matcher(segmento);
            if (i > 0 && cidadeUf.matches()) {
                cidade = Optional.of(cidadeUf.group(1).strip());
                uf = Optional.of(cidadeUf.group(2).toUpperCase(Locale.ROOT));
            } else {
                partesDoLogradouro.add(segmento);
            }
        }
        // "RUA COMPLETA, GOIANIA": sem "Cidade - UF", o ultimo trecho depois da rua e a cidade - se parecer cidade.
        if (cidade.isEmpty() && partesDoLogradouro.size() > 1 && pareceCidade(partesDoLogradouro.get(partesDoLogradouro.size() - 1))) {
            cidade = Optional.of(partesDoLogradouro.remove(partesDoLogradouro.size() - 1));
        }
        return new EnderecoParaBusca(String.join(", ", partesDoLogradouro), cidade, uf, cepEncontrado);
    }

    /** Rua e bairro sem as partes do imovel, com as abreviacoes por extenso, seguidos de cidade e UF. */
    public String textoLimpo() {
        List<String> partes = new ArrayList<>();
        for (String trecho : logradouro.split(",")) {
            String limpo = limparTrecho(trecho);
            if (!limpo.isEmpty()) {
                partes.add(limpo);
            }
        }
        cidade.ifPresent(partes::add);
        uf.ifPresent(partes::add);
        return String.join(", ", partes);
    }

    /** O endereco oficial do CEP so serve se for da cidade escrita no BDO; sem cidade escrita, nao da para conferir. */
    public boolean mesmaCidade(String outraCidade) {
        return cidade.isPresent() && outraCidade != null && semAcento(cidade.get()).equals(semAcento(outraCidade));
    }

    /** Cidade nao tem numero nem parte de imovel: "Qd K Lt 25" depois da rua e complemento, nao cidade. */
    private static boolean pareceCidade(String trecho) {
        return !trecho.matches(".*\\d.*") && PARTES_DO_IMOVEL.stream().noneMatch(parte -> parte.matcher(trecho).find());
    }

    private static String limparTrecho(String trecho) {
        String semImovel = trecho;
        for (Pattern parte : PARTES_DO_IMOVEL) {
            semImovel = parte.matcher(semImovel).replaceAll(" ");
        }
        List<String> palavras = List.of(semImovel.strip().split("\\s+")).stream().filter(palavra -> !palavra.isBlank()).toList();
        List<String> resultado = new ArrayList<>();
        for (int i = 0; i < palavras.size(); i++) {
            resultado.add(porExtenso(palavras.get(i), i, palavras.size()));
        }
        return String.join(" ", resultado);
    }

    private static String porExtenso(String palavra, int posicao, int total) {
        String chave = palavra.toLowerCase(Locale.ROOT).replaceAll("\\.$", "");
        String tipoLogradouro = TIPOS_DE_LOGRADOURO.get(chave);
        if (tipoLogradouro != null && posicao == 0 && total > 1) {
            return tipoLogradouro;
        }
        String tipoBairro = TIPOS_DE_BAIRRO.get(chave);
        if (tipoBairro != null && posicao != 1) {
            return tipoBairro;
        }
        String minuscula = palavra.toLowerCase(Locale.ROOT);
        return Character.toUpperCase(minuscula.charAt(0)) + minuscula.substring(1);
    }

    static String semAcento(String texto) {
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip();
    }
}
