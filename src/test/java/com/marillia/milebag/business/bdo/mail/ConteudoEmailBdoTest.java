package com.marillia.milebag.business.bdo.mail;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Properties;

import org.junit.jupiter.api.Test;

import jakarta.mail.Message;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;

class ConteudoEmailBdoTest {

    private static final String TELEX = "WM BDO AHL GYNLA10001/0013GMT/16SEP26\nNM01 FICTICIA";

    private final Session sessao = Session.getInstance(new Properties());

    @Test
    void encaminhadoComAnexoLeOTextoDentroDasPartesAninhadas() throws Exception {
        MimeMultipart alternativa = new MimeMultipart("alternative");
        alternativa.addBodyPart(parte(TELEX, "text/plain; charset=UTF-8"));
        alternativa.addBodyPart(parte("<p>outro</p>", "text/html; charset=UTF-8"));
        MimeBodyPart corpo = new MimeBodyPart();
        corpo.setContent(alternativa);
        MimeBodyPart anexo = parte("%PDF", "application/pdf");
        anexo.setDisposition(Part.ATTACHMENT);
        MimeMultipart misto = new MimeMultipart("mixed");
        misto.addBodyPart(corpo);
        misto.addBodyPart(anexo);

        assertThat(ConteudoEmailBdo.texto(relido(mensagemCom(misto))).strip()).isEqualTo(TELEX);
    }

    @Test
    void soHtmlViraTextoComAsQuebrasDeLinha() throws Exception {
        MimeMessage mensagem = new MimeMessage(sessao);
        mensagem.setContent("<html><head><style>p{}</style></head><body><p>WM BDO AHL GYNLA10001</p>"
                + "<div>NM01 FICTICIA&nbsp;&amp; CIA</div></body></html>", "text/html; charset=UTF-8");

        assertThat(ConteudoEmailBdo.texto(relido(mensagem))).isEqualTo("WM BDO AHL GYNLA10001\nNM01 FICTICIA & CIA");
    }

    @Test
    void semCorpoUsaOTelexAnexadoComoTxt() throws Exception {
        MimeBodyPart anexo = parte(TELEX, "text/plain; charset=UTF-8");
        anexo.setDisposition(Part.ATTACHMENT);
        anexo.setFileName("bdo.txt");
        MimeMultipart misto = new MimeMultipart("mixed");
        misto.addBodyPart(anexo);

        assertThat(ConteudoEmailBdo.texto(relido(mensagemCom(misto))).strip()).isEqualTo(TELEX);
    }

    @Test
    void destinatarioDoEncaminhamentoAutomaticoVemDoCabecalhoDeEntrega() throws Exception {
        MimeMessage mensagem = new MimeMessage(sessao);
        mensagem.setRecipients(Message.RecipientType.TO, "BDO da Empresa <bdo@cliente.com.br>");
        mensagem.addHeader("Delivered-To", "Conta.BDO+Empresa@gmail.com");

        assertThat(ConteudoEmailBdo.destinatarios(mensagem))
                .containsExactly("bdo@cliente.com.br", "conta.bdo+empresa@gmail.com");
    }

    @Test
    void remetentePermitidoPorEnderecoOuDominioEListaVaziaAceitaTodos() {
        String lista = "bdo@latam.com, @gol.com.br";

        assertThat(ConteudoEmailBdo.remetentePermitido("BDO@latam.com", lista)).isTrue();
        assertThat(ConteudoEmailBdo.remetentePermitido("x@gol.com.br", lista)).isTrue();
        assertThat(ConteudoEmailBdo.remetentePermitido("x@gol.com.br.evil.com", lista)).isFalse();
        assertThat(ConteudoEmailBdo.remetentePermitido(null, lista)).isFalse();
        assertThat(ConteudoEmailBdo.remetentePermitido("qualquer@x.com", " ")).isTrue();
    }

    @Test
    void remetenteEmMinusculasEAssuntoAusenteTemTextoPadrao() throws Exception {
        MimeMessage mensagem = new MimeMessage(sessao);
        mensagem.setFrom(new InternetAddress("Cia <BDO@Cia.com>"));

        assertThat(ConteudoEmailBdo.remetente(mensagem)).isEqualTo("bdo@cia.com");
        assertThat(ConteudoEmailBdo.assunto(mensagem)).isEqualTo("(sem assunto)");
    }

    @Test
    void remetenteSoValeComDmarcOuDkimConfirmadoPeloServidorQueRecebeu() throws Exception {
        MimeMessage aprovada = new MimeMessage(sessao);
        aprovada.addHeader("Authentication-Results", "mx.google.com;\r\n       dkim=pass header.i=@latam.com header.s=s1;"
                + "\r\n       dmarc=pass (p=REJECT) header.from=latam.com");
        MimeMessage soDkimDoSubdominio = new MimeMessage(sessao);
        soDkimDoSubdominio.addHeader("Authentication-Results", "mx.google.com; dkim=pass header.d=latam.com; spf=fail");

        assertThat(ConteudoEmailBdo.remetenteAutenticado(aprovada, "bdo@latam.com", "mx.google.com")).isTrue();
        assertThat(ConteudoEmailBdo.remetenteAutenticado(soDkimDoSubdominio, "bdo@br.latam.com", "mx.google.com")).isTrue();
    }

    @Test
    void remetenteForjadoNaoPassaNemComCabecalhoFalsoMaisAbaixo() throws Exception {
        MimeMessage forjada = new MimeMessage(sessao);
        forjada.addHeader("Authentication-Results", "mx.google.com; dkim=none; spf=softfail; dmarc=fail header.from=latam.com");
        forjada.addHeader("Authentication-Results", "mx.google.com; dmarc=pass header.from=latam.com");
        MimeMessage outroServidor = new MimeMessage(sessao);
        outroServidor.addHeader("Authentication-Results", "golpe.com; dmarc=pass header.from=latam.com");
        MimeMessage dkimDeOutroDominio = new MimeMessage(sessao);
        dkimDeOutroDominio.addHeader("Authentication-Results", "mx.google.com; dkim=pass header.d=golpelatam.com");

        assertThat(ConteudoEmailBdo.remetenteAutenticado(forjada, "bdo@latam.com", "mx.google.com")).isFalse();
        assertThat(ConteudoEmailBdo.remetenteAutenticado(outroServidor, "bdo@latam.com", "mx.google.com")).isFalse();
        assertThat(ConteudoEmailBdo.remetenteAutenticado(dkimDeOutroDominio, "bdo@latam.com", "mx.google.com")).isFalse();
        assertThat(ConteudoEmailBdo.remetenteAutenticado(new MimeMessage(sessao), "bdo@latam.com", "mx.google.com")).isFalse();
    }

    @Test
    void maisDeUmRemetenteNaoIdentificaNinguem() throws Exception {
        MimeMessage mensagem = new MimeMessage(sessao);
        mensagem.addFrom(InternetAddress.parse("bdo@latam.com, golpe@x.com"));

        assertThat(ConteudoEmailBdo.remetente(mensagem)).isNull();
    }

    @Test
    void partesAninhadasDemaisRecusamOEmailEmVezDeTravarALeitura() throws Exception {
        MimeMultipart atual = new MimeMultipart("mixed");
        atual.addBodyPart(parte(TELEX, "text/plain; charset=UTF-8"));
        for (int i = 0; i < ConteudoEmailBdo.PROFUNDIDADE_MAXIMA + 2; i++) {
            MimeBodyPart embrulho = new MimeBodyPart();
            embrulho.setContent(atual);
            atual = new MimeMultipart("mixed");
            atual.addBodyPart(embrulho);
        }
        MimeMessage mensagem = relido(mensagemCom(atual));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> ConteudoEmailBdo.texto(mensagem))
                .isInstanceOf(IllegalStateException.class);
    }

    private MimeMessage mensagemCom(MimeMultipart conteudo) throws Exception {
        MimeMessage mensagem = new MimeMessage(sessao);
        mensagem.setContent(conteudo);
        return mensagem;
    }

    /** Grava e le de volta, como chega do servidor IMAP: os tipos e as partes vem do texto do e-mail. */
    private MimeMessage relido(MimeMessage mensagem) throws Exception {
        mensagem.saveChanges();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        mensagem.writeTo(bytes);
        return new MimeMessage(sessao, new ByteArrayInputStream(bytes.toByteArray()));
    }

    private static MimeBodyPart parte(String conteudo, String tipo) throws Exception {
        MimeBodyPart parte = new MimeBodyPart();
        parte.setContent(conteudo, tipo);
        return parte;
    }
}
