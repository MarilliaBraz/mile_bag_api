package com.marillia.milebag.business.conferencia.service;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * RD26: quando dois numeros de etiqueta sao da mesma mala. Sem banco; o app tem a mesma regra
 * ({@code conferenciaEtiqueta.ts}) para avisar o motorista sem internet.
 */
public final class ComparadorEtiqueta {

    private static final Pattern DEZ_DIGITOS = Pattern.compile("[0-9]{10}");
    /** Companhia de 2 caracteres (codigo IATA) e serie de 6 digitos: LA123456. */
    private static final Pattern COMPANHIA_E_SERIE = Pattern.compile("([A-Z]{2}|[A-Z][0-9]|[0-9][A-Z])[0-9]{6}");
    private static final int DIGITOS_DA_SERIE = 6;

    private ComparadorEtiqueta() {
    }

    public enum Comparacao {
        IGUAL,
        /** Uma forma curta e outra de 10 digitos com a mesma serie: falta confirmar a companhia impressa. */
        SERIE_IGUAL,
        DIFERENTE
    }

    public static Comparacao comparar(String esperado, String lido) {
        String a = normalizar(esperado);
        String b = normalizar(lido);
        if (a.isEmpty() || b.isEmpty()) {
            return Comparacao.DIFERENTE;
        }
        if (a.equals(b)) {
            return Comparacao.IGUAL;
        }
        boolean formasDiferentes = curta(a) && longa(b) || longa(a) && curta(b);
        return formasDiferentes && serie(a).equals(serie(b)) ? Comparacao.SERIE_IGUAL : Comparacao.DIFERENTE;
    }

    /** Maiusculas, so letras e digitos (tira espacos, hifens e barras). */
    public static String normalizar(String numero) {
        return numero == null ? "" : numero.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    /** As etiquetas do BDO, que guarda varias separadas por virgula. */
    public static List<String> etiquetas(String doBdo) {
        return doBdo == null ? List.of() : Arrays.stream(doBdo.split("[,;]")).map(String::trim).filter(e -> !normalizar(e).isEmpty()).toList();
    }

    private static boolean curta(String numero) {
        return COMPANHIA_E_SERIE.matcher(numero).matches();
    }

    private static boolean longa(String numero) {
        return DEZ_DIGITOS.matcher(numero).matches();
    }

    private static String serie(String numero) {
        return numero.substring(numero.length() - DIGITOS_DA_SERIE);
    }
}
