package com.marillia.milebag.business.bdo.mail;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.marillia.milebag.business.tenant.service.UsuarioConsultaService;
import com.marillia.milebag.core.mail.EmailSender;

/**
 * Avisa por e-mail os administradores da empresa quando um e-mail enviado ao endereco de BDO dela nao virou BDO - sem
 * isso o e-mail so ficava marcado como lido e registrado no log, e ninguem sabia que a bagagem precisava ser incluida
 * pelo painel. Pressupoe o tenant da empresa em {@code TenantContext} (ver {@link BdoEmailListener}). Nunca lanca: uma
 * falha de envio nao pode travar a leitura da caixa.
 */
@Component
public class AvisoBdoEmailRecusado {

    private static final Logger log = LoggerFactory.getLogger(AvisoBdoEmailRecusado.class);

    /** Por que o e-mail nao virou BDO, com o que a empresa deve fazer, no texto do aviso. */
    enum Motivo {
        NAO_RECONHECIDO("o texto nao foi reconhecido como um BDO do WorldTracer (faltou numero, passageiro ou endereco).",
                "Inclua o BDO pelo painel (Entregas > Incluir BDO), colando o texto do e-mail."),
        REMETENTE_NAO_AUTORIZADO("o remetente nao esta na lista de remetentes autorizados da empresa.",
                "Se o remetente for legitimo, inclua o BDO pelo painel e peca ao suporte do Milebag para autoriza-lo."),
        NUMERO_REPETIDO("ja existe um BDO com este numero na empresa.",
                "Nada a fazer se for o mesmo BDO reenviado. Se for outra bagagem, inclua pelo painel."),
        RECUSADO_PELO_SISTEMA("o sistema nao conseguiu gravar os dados recebidos.",
                "Inclua o BDO pelo painel (Entregas > Incluir BDO), colando o texto do e-mail.");

        private final String explicacao;
        private final String orientacao;

        Motivo(String explicacao, String orientacao) {
            this.explicacao = explicacao;
            this.orientacao = orientacao;
        }
    }

    private final EmailSender emailSender;
    private final UsuarioConsultaService usuarioConsultaService;

    public AvisoBdoEmailRecusado(EmailSender emailSender, UsuarioConsultaService usuarioConsultaService) {
        this.emailSender = emailSender;
        this.usuarioConsultaService = usuarioConsultaService;
    }

    void avisar(Motivo motivo, String remetente, String assunto) {
        try {
            List<String> destinatarios = usuarioConsultaService.emailsDosAdministradoresAtivos();
            if (destinatarios.isEmpty()) {
                log.warn("E-mail de BDO nao criado ({}) e nenhum administrador com e-mail para avisar.", motivo);
                return;
            }
            String titulo = "[Milebag] E-mail de BDO nao processado: " + assunto;
            String corpo = corpo(motivo, remetente, assunto);
            for (String destinatario : destinatarios) {
                enviar(destinatario, titulo, corpo);
            }
        } catch (RuntimeException e) {
            log.error("Falha ao avisar os administradores de um e-mail de BDO nao processado ({}).", motivo, e);
        }
    }

    String corpo(Motivo motivo, String remetente, String assunto) {
        return "Um e-mail enviado ao endereco de BDO da sua empresa nao foi transformado em BDO.\n\n"
                + "De: " + (remetente == null ? "(remetente nao informado)" : remetente) + "\n"
                + "Assunto: " + assunto + "\n\n"
                + "Motivo: " + motivo.explicacao + "\n\n"
                + motivo.orientacao;
    }

    private void enviar(String destinatario, String titulo, String corpo) {
        try {
            emailSender.enviar(destinatario, titulo, corpo);
        } catch (Exception e) {
            log.error("Falha ao avisar {} de um e-mail de BDO nao processado.", destinatario, e);
        }
    }
}
