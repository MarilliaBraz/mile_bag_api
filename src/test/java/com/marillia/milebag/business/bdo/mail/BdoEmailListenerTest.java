package com.marillia.milebag.business.bdo.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.marillia.milebag.business.bdo.mail.AvisoBdoEmailRecusado.Motivo;
import com.marillia.milebag.business.bdo.model.CamposExtraidosBdo;
import com.marillia.milebag.business.bdo.service.BdoService;
import com.marillia.milebag.core.config.ImapProperties;

import jakarta.mail.Flags;
import jakarta.mail.Message;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

@ExtendWith(MockitoExtension.class)
class BdoEmailListenerTest {

    private static final String ENDERECO = "conta.bdo+empresa@gmail.com";
    private static final CamposExtraidosBdo CAMPOS = new CamposExtraidosBdo("GYNLA10001", null, null, null, null, null, null);

    @Mock
    private TenantEmailBdoRepository tenantEmailBdoRepository;
    @Mock
    private BdoTelexParser bdoTelexParser;
    @Mock
    private BdoService bdoService;
    @Mock
    private AvisoBdoEmailRecusado aviso;
    @Mock
    private ImapProperties imapProperties;

    private BdoEmailListener listener;
    private final TenantEmailBdo caixa = new TenantEmailBdo();

    @BeforeEach
    void setUp() {
        listener = new BdoEmailListener(imapProperties, tenantEmailBdoRepository, bdoTelexParser, bdoService, aviso);
        caixa.setTenantId(UUID.randomUUID());
        caixa.setEndereco(ENDERECO);
    }

    @Test
    void encaminhamentoAutomaticoIdentificaAEmpresaPeloCabecalhoDeEntregaECriaOBdo() throws Exception {
        MimeMessage mensagem = mensagem("bdo@cia.com", "bdo@cliente.com.br");
        mensagem.addHeader("Delivered-To", ENDERECO);
        when(bdoTelexParser.parsear(anyString())).thenReturn(Optional.of(CAMPOS));
        when(bdoService.criarAutomatico(eq(CAMPOS), anyString())).thenReturn(true);

        listener.processarMensagem(mensagem, Map.of(ENDERECO, caixa));

        verify(bdoService).criarAutomatico(eq(CAMPOS), anyString());
        verifyNoInteractions(aviso);
        assertThat(mensagem.isSet(Flags.Flag.SEEN)).isTrue();
    }

    @Test
    void numeroRepetidoNaoCriaDeNovoEAvisaOsAdministradores() throws Exception {
        MimeMessage mensagem = mensagem("bdo@cia.com", ENDERECO);
        when(bdoTelexParser.parsear(anyString())).thenReturn(Optional.of(CAMPOS));
        when(bdoService.criarAutomatico(eq(CAMPOS), anyString())).thenReturn(false);

        listener.processarMensagem(mensagem, Map.of(ENDERECO, caixa));

        verify(aviso).avisar(Motivo.NUMERO_REPETIDO, "bdo@cia.com", "BDO GYNLA10001");
        assertThat(mensagem.isSet(Flags.Flag.SEEN)).isTrue();
    }

    @Test
    void remetenteForaDaListaNaoCriaBdoEAvisa() throws Exception {
        caixa.setRemetentesPermitidos("@latam.com");
        MimeMessage mensagem = mensagem("golpe@outro.com", ENDERECO);

        listener.processarMensagem(mensagem, Map.of(ENDERECO, caixa));

        verify(aviso).avisar(Motivo.REMETENTE_NAO_AUTORIZADO, "golpe@outro.com", "BDO GYNLA10001");
        verifyNoInteractions(bdoTelexParser, bdoService);
        assertThat(mensagem.isSet(Flags.Flag.SEEN)).isTrue();
    }

    @Test
    void remetenteDaListaSemConfirmacaoDoServidorERecusado() throws Exception {
        caixa.setRemetentesPermitidos("@latam.com");
        when(imapProperties.servidorAutenticacao()).thenReturn("mx.google.com");
        MimeMessage forjada = mensagem("bdo@latam.com", ENDERECO);
        forjada.addHeader("Authentication-Results", "mx.google.com; spf=softfail; dmarc=fail header.from=latam.com");

        listener.processarMensagem(forjada, Map.of(ENDERECO, caixa));

        verify(aviso).avisar(Motivo.REMETENTE_NAO_AUTORIZADO, "bdo@latam.com", "BDO GYNLA10001");
        verifyNoInteractions(bdoTelexParser, bdoService);
    }

    @Test
    void remetenteDaListaConfirmadoPeloServidorCriaOBdo() throws Exception {
        caixa.setRemetentesPermitidos("@latam.com");
        when(imapProperties.servidorAutenticacao()).thenReturn("mx.google.com");
        MimeMessage legitima = mensagem("bdo@latam.com", ENDERECO);
        legitima.addHeader("Authentication-Results", "mx.google.com; dmarc=pass (p=REJECT) header.from=latam.com");
        when(bdoTelexParser.parsear(anyString())).thenReturn(Optional.of(CAMPOS));
        when(bdoService.criarAutomatico(eq(CAMPOS), anyString())).thenReturn(true);

        listener.processarMensagem(legitima, Map.of(ENDERECO, caixa));

        verify(bdoService).criarAutomatico(eq(CAMPOS), anyString());
        verifyNoInteractions(aviso);
    }

    @Test
    void textoNaoReconhecidoAvisaEmVezDeSoIrParaOLog() throws Exception {
        MimeMessage mensagem = mensagem("bdo@cia.com", ENDERECO);
        when(bdoTelexParser.parsear(anyString())).thenReturn(Optional.empty());

        listener.processarMensagem(mensagem, Map.of(ENDERECO, caixa));

        verify(aviso).avisar(Motivo.NAO_RECONHECIDO, "bdo@cia.com", "BDO GYNLA10001");
        verify(bdoService, never()).criarAutomatico(any(), any());
    }

    @Test
    void enderecoQueSoContemOCadastradoNaoEConfundidoComEle() throws Exception {
        MimeMessage mensagem = mensagem("bdo@cia.com", "outra" + ENDERECO);

        listener.processarMensagem(mensagem, Map.of(ENDERECO, caixa));

        verifyNoInteractions(bdoTelexParser, bdoService, aviso);
        assertThat(mensagem.isSet(Flags.Flag.SEEN)).isTrue();
    }

    private static MimeMessage mensagem(String de, String para) throws Exception {
        MimeMessage mensagem = new MimeMessage(Session.getInstance(new Properties()));
        mensagem.setFrom(new InternetAddress(de));
        mensagem.setRecipients(Message.RecipientType.TO, para);
        mensagem.setSubject("BDO GYNLA10001");
        mensagem.setText("WM BDO AHL GYNLA10001");
        return mensagem;
    }
}
