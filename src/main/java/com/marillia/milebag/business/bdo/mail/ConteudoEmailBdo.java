package com.marillia.milebag.business.bdo.mail;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import jakarta.mail.Address;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

/**
 * Leitura de um e-mail de BDO independente do formato em que chegou: texto puro, HTML, e-mail encaminhado (partes
 * dentro de partes) ou telex como anexo .txt. Tambem resolve para quem o e-mail foi entregue - inclusive quando chega
 * por encaminhamento automatico, em que o "Para" continua sendo o endereco original e o nosso so aparece no
 * cabecalho de entrega - e se o remetente esta autorizado pela empresa.
 */
final class ConteudoEmailBdo {

    /** Cabecalhos de entrega que o servidor acrescenta com o endereco que de fato recebeu o e-mail. */
    private static final String[] CABECALHOS_ENTREGA = {"Delivered-To", "X-Original-To", "X-Forwarded-To", "Envelope-To"};

    private static final Pattern BLOCO_INVISIVEL = Pattern.compile("(?is)<(script|style|head)[^>]*>.*?</\\1>");
    private static final Pattern QUEBRA_HTML = Pattern.compile("(?i)<br\\s*/?>|</p>|</div>|</tr>|</li>|</h[1-6]>");
    private static final Pattern TAG_HTML = Pattern.compile("<[^>]+>");
    private static final Pattern ESPACOS_NO_FIM = Pattern.compile("[ \\t]+\\n");

    private ConteudoEmailBdo() {
    }

    /**
     * Texto do e-mail: primeiro o texto puro do corpo; sem ele, o HTML convertido em texto; sem nenhum dos dois, um
     * anexo de texto. Vazio se nada disso existir.
     */
    static String texto(Part mensagem) throws MessagingException, IOException {
        String texto = procurar(mensagem, Tipo.TEXTO);
        if (texto.isBlank()) {
            texto = semHtml(procurar(mensagem, Tipo.HTML));
        }
        if (texto.isBlank()) {
            texto = procurar(mensagem, Tipo.ANEXO_TEXTO);
        }
        return texto;
    }

    private enum Tipo { TEXTO, HTML, ANEXO_TEXTO }

    private static String procurar(Part parte, Tipo tipo) throws MessagingException, IOException {
        if (parte.isMimeType("multipart/*") && parte.getContent() instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                String achado = procurar(multipart.getBodyPart(i), tipo);
                if (!achado.isBlank()) {
                    return achado;
                }
            }
            return "";
        }
        if (parte.isMimeType("message/rfc822") && parte.getContent() instanceof Part encaminhada) {
            return procurar(encaminhada, tipo);
        }
        boolean anexo = Part.ATTACHMENT.equalsIgnoreCase(parte.getDisposition());
        boolean combina = switch (tipo) {
            case TEXTO -> parte.isMimeType("text/plain") && !anexo;
            case HTML -> parte.isMimeType("text/html") && !anexo;
            case ANEXO_TEXTO -> parte.isMimeType("text/plain") && anexo;
        };
        return combina ? String.valueOf(parte.getContent()) : "";
    }

    static String semHtml(String html) {
        if (html.isBlank()) {
            return "";
        }
        String texto = BLOCO_INVISIVEL.matcher(html).replaceAll("");
        texto = QUEBRA_HTML.matcher(texto).replaceAll("\n");
        texto = TAG_HTML.matcher(texto).replaceAll("");
        texto = texto.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&");
        return ESPACOS_NO_FIM.matcher(texto).replaceAll("\n").strip();
    }

    /** Enderecos (so a parte nome@dominio, em minusculas) a quem o e-mail foi enviado ou entregue. */
    static Set<String> destinatarios(Message mensagem) throws MessagingException {
        Set<String> enderecos = new LinkedHashSet<>();
        Address[] visiveis = mensagem.getAllRecipients();
        if (visiveis != null) {
            for (Address endereco : visiveis) {
                acrescentar(enderecos, endereco);
            }
        }
        for (String cabecalho : CABECALHOS_ENTREGA) {
            String[] valores = mensagem.getHeader(cabecalho);
            if (valores == null) {
                continue;
            }
            for (String valor : valores) {
                acrescentarDeTexto(enderecos, valor);
            }
        }
        return enderecos;
    }

    /** Endereco do remetente em minusculas, ou nulo se o e-mail nao informar um valido. */
    static String remetente(Message mensagem) throws MessagingException {
        Address[] de = mensagem.getFrom();
        if (de == null || de.length == 0) {
            return null;
        }
        return endereco(de[0]);
    }

    /**
     * Lista vazia (ou nula) aceita qualquer remetente. Cada item, separado por virgula, ponto e virgula ou espaco, e um
     * endereco exato ({@code bdo@cia.com}) ou um dominio inteiro ({@code @cia.com}).
     */
    static boolean remetentePermitido(String remetente, String permitidos) {
        if (permitidos == null || permitidos.isBlank()) {
            return true;
        }
        if (remetente == null) {
            return false;
        }
        String alvo = remetente.toLowerCase(Locale.ROOT);
        for (String item : permitidos.toLowerCase(Locale.ROOT).split("[,;\\s]+")) {
            if (item.isEmpty()) {
                continue;
            }
            boolean dominio = item.startsWith("@");
            if (dominio ? alvo.endsWith(item) : alvo.equals(item)) {
                return true;
            }
        }
        return false;
    }

    /** Assunto numa linha so, para citar no aviso sem permitir quebra de cabecalho. */
    static String assunto(Message mensagem) throws MessagingException {
        String assunto = mensagem.getSubject();
        return assunto == null ? "(sem assunto)" : assunto.replaceAll("[\\r\\n]+", " ").strip();
    }

    private static void acrescentar(Set<String> enderecos, Address endereco) {
        String limpo = endereco(endereco);
        if (limpo != null) {
            enderecos.add(limpo);
        }
    }

    private static void acrescentarDeTexto(Set<String> enderecos, String valor) {
        try {
            for (InternetAddress endereco : InternetAddress.parseHeader(valor, false)) {
                acrescentar(enderecos, endereco);
            }
        } catch (AddressException e) {
            // Cabecalho malformado: os demais destinatarios ainda podem identificar a empresa.
        }
    }

    private static String endereco(Address endereco) {
        if (endereco instanceof InternetAddress internet && internet.getAddress() != null) {
            return internet.getAddress().strip().toLowerCase(Locale.ROOT);
        }
        return null;
    }
}
