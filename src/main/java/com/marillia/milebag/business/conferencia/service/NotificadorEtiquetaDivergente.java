package com.marillia.milebag.business.conferencia.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.marillia.milebag.business.conferencia.model.EtiquetaDivergente;
import com.marillia.milebag.business.conferencia.model.MomentoConferencia;
import com.marillia.milebag.core.mail.EmailSender;

/**
 * Avisa por e-mail os administradores da empresa de uma etiqueta divergente (HU40). Depois do commit e sem nunca lancar:
 * a falha do e-mail nao desfaz a retirada nem a entrega, e o selo e o historico continuam na tela Entregas.
 */
@Component
public class NotificadorEtiquetaDivergente {

    private static final Logger log = LoggerFactory.getLogger(NotificadorEtiquetaDivergente.class);

    private final EmailSender emailSender;

    public NotificadorEtiquetaDivergente(EmailSender emailSender) {
        this.emailSender = emailSender;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void aoDivergir(EtiquetaDivergente evento) {
        if (evento.destinatarios().isEmpty()) {
            log.warn("Etiqueta divergente na entrega {} sem administrador com e-mail para avisar.", evento.entregaId());
        }
        for (String destinatario : evento.destinatarios()) {
            try {
                emailSender.enviar(destinatario, assunto(evento), corpo(evento));
            } catch (Exception e) {
                log.error("Falha ao avisar a empresa da etiqueta divergente na entrega {}.", evento.entregaId(), e);
            }
        }
    }

    static String assunto(EtiquetaDivergente evento) {
        return "[Milebag] Etiqueta diferente no BDO " + bdo(evento);
    }

    static String corpo(EtiquetaDivergente evento) {
        String etapa = evento.momento() == MomentoConferencia.RETIRADA ? "na retirada" : "na entrega";
        return "A etiqueta lida " + etapa + " não é a do BDO " + bdo(evento) + ".\n\n"
                + "- " + String.join("\n- ", evento.malas()) + "\n\n"
                + "Motorista: " + (evento.motoristaNome() == null ? "não identificado" : evento.motoristaNome()) + ".\n\n"
                + "A etapa não foi bloqueada. Confira se a mala é a certa em Entregas, no histórico deste BDO.";
    }

    private static String bdo(EtiquetaDivergente evento) {
        return evento.bdoNumero() == null ? "sem número" : evento.bdoNumero();
    }
}
