package com.marillia.milebag.business.mensagem.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.marillia.milebag.business.entrega.service.EntregaService;
import com.marillia.milebag.business.mensagem.model.TelegramUpdate;
import com.marillia.milebag.business.mensagem.service.MensagemService;
import com.marillia.milebag.business.tenant.service.TenantService;
import com.marillia.milebag.core.config.TelegramProperties;

/** Auditoria de seguranca (2026-12): o webhook so aceita a chamada com o segredo certo e o Telegram ligado. */
class TelegramWebhookControllerTest {

    private static final String SEGREDO = "segredo-do-webhook-de-teste";

    private final TenantService tenantService = mock(TenantService.class);
    private final EntregaService entregaService = mock(EntregaService.class);
    private final MensagemService mensagemService = mock(MensagemService.class);

    private TelegramWebhookController controller(boolean habilitado, String segredo) {
        TelegramProperties properties = new TelegramProperties(habilitado, "token", "bot", segredo, "https://api.telegram.org");
        return new TelegramWebhookController(properties, tenantService, entregaService, mensagemService);
    }

    private static TelegramUpdate mensagem(String texto) {
        return new TelegramUpdate(new TelegramUpdate.TelegramMessage(new TelegramUpdate.TelegramChat(42L), texto));
    }

    @Test
    void segredoVazioNaConfiguracaoRecusaCabecalhoVazio() {
        var resposta = controller(true, "").receber("", mensagem("oi"));

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(tenantService, mensagemService);
    }

    @Test
    void telegramDesligadoRecusaMesmoComOSegredoCerto() {
        var resposta = controller(false, SEGREDO).receber(SEGREDO, mensagem("oi"));

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(tenantService, mensagemService);
    }

    @Test
    void segredoErradoOuAusenteERecusado() {
        TelegramWebhookController controller = controller(true, SEGREDO);

        assertThat(controller.receber("outro", mensagem("oi")).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(controller.receber(null, mensagem("oi")).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        verifyNoInteractions(tenantService, mensagemService);
    }

    @Test
    void segredoCertoComTelegramLigadoProcessaAMensagem() {
        UUID tenantId = UUID.randomUUID();
        when(tenantService.listarTodosOsIds()).thenReturn(List.of(tenantId));
        when(mensagemService.processarAtualizacaoTelegram(42L, "oi")).thenReturn(true);

        var resposta = controller(true, SEGREDO).receber(SEGREDO, mensagem("oi"));

        assertThat(resposta.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(mensagemService).processarAtualizacaoTelegram(42L, "oi");
    }
}
