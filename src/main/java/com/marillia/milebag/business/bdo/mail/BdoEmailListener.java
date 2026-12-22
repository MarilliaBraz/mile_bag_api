package com.marillia.milebag.business.bdo.mail;

import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.marillia.milebag.business.bdo.mail.AvisoBdoEmailRecusado.Motivo;
import com.marillia.milebag.business.bdo.model.CamposExtraidosBdo;
import com.marillia.milebag.business.bdo.service.BdoService;
import com.marillia.milebag.core.config.ImapProperties;
import com.marillia.milebag.core.config.security.TenantContext;

import jakarta.mail.Flags;
import jakarta.mail.Folder;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.Store;
import jakarta.mail.search.FlagTerm;

/**
 * Monitora, via IMAP, a caixa de entrada compartilhada de recebimento de
 * BDO (RF21) e cria BDOs automaticamente a partir de e-mails reconhecidos.
 *
 * <p>Um unico endereco IMAP recebe os enderecos de BDO de todas as empresas
 * (ex.: {@code conta+empresa@...}); a empresa e resolvida comparando os
 * destinatarios do e-mail - inclusive o cabecalho de entrega, que traz o
 * nosso endereco quando a mensagem chega por encaminhamento automatico - com
 * {@link TenantEmailBdoRepository}. Nao ha JWT nesta via de entrada, entao
 * {@link TenantContext} e definido manualmente antes de persistir (mesmo
 * papel que {@code JwtAuthenticationFilter} cumpre para requisicoes HTTP).</p>
 *
 * <p>Le a pasta INBOX e marca como lidas todas as mensagens que processa: a
 * conta precisa ser dedicada a BDOs.</p>
 */
@Component
public class BdoEmailListener {

    private static final Logger log = LoggerFactory.getLogger(BdoEmailListener.class);

    private final ImapProperties imapProperties;
    private final TenantEmailBdoRepository tenantEmailBdoRepository;
    private final BdoTelexParser bdoTelexParser;
    private final BdoService bdoService;
    private final AvisoBdoEmailRecusado avisoRecusado;

    public BdoEmailListener(
            ImapProperties imapProperties,
            TenantEmailBdoRepository tenantEmailBdoRepository,
            BdoTelexParser bdoTelexParser,
            BdoService bdoService,
            AvisoBdoEmailRecusado avisoRecusado) {
        this.imapProperties = imapProperties;
        this.tenantEmailBdoRepository = tenantEmailBdoRepository;
        this.bdoTelexParser = bdoTelexParser;
        this.bdoService = bdoService;
        this.avisoRecusado = avisoRecusado;
    }

    @Scheduled(fixedDelayString = "${milebag.imap.intervalo-consulta-ms:60000}")
    public void consultarCaixaDeEntrada() {
        if (!imapProperties.habilitado()) {
            return;
        }

        Map<String, TenantEmailBdo> caixaPorEndereco = carregarCaixasPorEndereco();
        if (caixaPorEndereco.isEmpty()) {
            return;
        }

        Properties propriedadesSessao = new Properties();
        propriedadesSessao.put("mail.store.protocol", "imaps");
        Session sessao = Session.getInstance(propriedadesSessao);

        try {
            Store store = sessao.getStore("imaps");
            try {
                store.connect(imapProperties.host(), imapProperties.port(), imapProperties.usuario(), imapProperties.senha());
                consultarInbox(store, caixaPorEndereco);
            } finally {
                store.close();
            }
        } catch (MessagingException e) {
            log.error("Falha ao consultar a caixa de entrada de recebimento de BDO.", e);
        }
    }

    private void consultarInbox(Store store, Map<String, TenantEmailBdo> caixaPorEndereco) throws MessagingException {
        Folder inbox = store.getFolder("INBOX");
        try {
            inbox.open(Folder.READ_WRITE);
            Message[] mensagensNaoLidas = inbox.search(new FlagTerm(new Flags(Flags.Flag.SEEN), false));
            for (Message mensagem : mensagensNaoLidas) {
                processarMensagem(mensagem, caixaPorEndereco);
            }
        } finally {
            // Se open() falhou a pasta segue fechada e close() lancaria IllegalStateException, escondendo o erro real.
            if (inbox.isOpen()) {
                inbox.close(false);
            }
        }
    }

    void processarMensagem(Message mensagem, Map<String, TenantEmailBdo> caixaPorEndereco) {
        TenantEmailBdo caixa;
        try {
            caixa = resolverCaixa(mensagem, caixaPorEndereco);
        } catch (MessagingException e) {
            log.error("Falha ao ler os destinatarios de um e-mail de BDO - mantido para nova tentativa.", e);
            return;
        }
        if (caixa == null) {
            log.warn("E-mail recebido nao corresponde a nenhuma caixa de empresa cadastrada - ignorado.");
            marcarComoLido(mensagem);
            return;
        }

        TenantContext.set(caixa.getTenantId());
        try {
            processarParaEmpresa(mensagem, caixa);
            marcarComoLido(mensagem);
        } catch (MessagingException | IOException e) {
            log.error("Falha ao processar e-mail de recebimento de BDO - mantido para nova tentativa.", e);
        } catch (RuntimeException e) {
            // Conteudo que o banco recusa (V49): repetir nao adianta e prenderia os e-mails seguintes a cada ciclo.
            // Fica lido e a empresa e avisada para incluir o BDO pelo painel.
            log.error("E-mail de BDO recusado ({}) - marcado como lido para nao travar a caixa; incluir pelo painel.",
                    e.getClass().getSimpleName(), e);
            avisoRecusado.avisar(Motivo.RECUSADO_PELO_SISTEMA, remetenteOuNulo(mensagem), assuntoOuPadrao(mensagem));
            marcarComoLido(mensagem);
        } finally {
            TenantContext.clear();
        }
    }

    private void processarParaEmpresa(Message mensagem, TenantEmailBdo caixa) throws MessagingException, IOException {
        String remetente = ConteudoEmailBdo.remetente(mensagem);
        String assunto = ConteudoEmailBdo.assunto(mensagem);
        if (!remetenteAceito(mensagem, remetente, caixa)) {
            log.warn("E-mail de BDO para {} de remetente nao autorizado ({}) - nao criado.", caixa.getEndereco(), remetente);
            avisoRecusado.avisar(Motivo.REMETENTE_NAO_AUTORIZADO, remetente, assunto);
            return;
        }

        String corpo = ConteudoEmailBdo.texto(mensagem);
        Optional<CamposExtraidosBdo> campos = bdoTelexParser.parsear(corpo);
        if (campos.isEmpty()) {
            // FR-007: sem tela de conferencia nesta via, um registro parcial
            // nao poderia ser corrigido depois - nenhum BDO e criado.
            log.warn("E-mail para {} nao reconhecido como telex WorldTracer valido "
                    + "(campos obrigatorios ausentes) - tratamento manual necessario.", caixa.getEndereco());
            avisoRecusado.avisar(Motivo.NAO_RECONHECIDO, remetente, assunto);
            return;
        }
        if (!bdoService.criarAutomatico(campos.get(), corpo)) {
            avisoRecusado.avisar(Motivo.NUMERO_REPETIDO, remetente, assunto);
        }
    }

    /** Com lista de remetentes, o remetente precisa estar nela e ter sido confirmado pelo servidor que recebeu. */
    private boolean remetenteAceito(Message mensagem, String remetente, TenantEmailBdo caixa) throws MessagingException {
        String permitidos = caixa.getRemetentesPermitidos();
        if (permitidos == null || permitidos.isBlank()) {
            return true;
        }
        return ConteudoEmailBdo.remetentePermitido(remetente, permitidos)
                && ConteudoEmailBdo.remetenteAutenticado(mensagem, remetente, imapProperties.servidorAutenticacao());
    }

    private void marcarComoLido(Message mensagem) {
        try {
            mensagem.setFlag(Flags.Flag.SEEN, true);
        } catch (MessagingException e) {
            log.warn("Nao foi possivel marcar o e-mail de BDO como lido.", e);
        }
    }

    private static TenantEmailBdo resolverCaixa(Message mensagem, Map<String, TenantEmailBdo> caixaPorEndereco)
            throws MessagingException {
        for (String destinatario : ConteudoEmailBdo.destinatarios(mensagem)) {
            TenantEmailBdo caixa = caixaPorEndereco.get(destinatario);
            if (caixa != null) {
                return caixa;
            }
        }
        return null;
    }

    private static String remetenteOuNulo(Message mensagem) {
        try {
            return ConteudoEmailBdo.remetente(mensagem);
        } catch (MessagingException e) {
            return null;
        }
    }

    private static String assuntoOuPadrao(Message mensagem) {
        try {
            return ConteudoEmailBdo.assunto(mensagem);
        } catch (MessagingException e) {
            return "(assunto ilegivel)";
        }
    }

    private Map<String, TenantEmailBdo> carregarCaixasPorEndereco() {
        return tenantEmailBdoRepository.findAll().stream()
                .collect(Collectors.toMap(caixa -> caixa.getEndereco().strip().toLowerCase(Locale.ROOT), Function.identity()));
    }
}
