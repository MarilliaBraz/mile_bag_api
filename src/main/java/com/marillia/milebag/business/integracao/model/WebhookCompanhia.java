package com.marillia.milebag.business.integracao.model;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** V68: endereco HTTPS que recebe o aviso automatico da companhia; o segredo assina cada aviso (HMAC-SHA256). */
@Entity
@Table(name = "webhook_companhia")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WebhookCompanhia {

    @Id
    @Column(name = "companhia_id")
    private UUID companhiaId;

    @Column(nullable = false, length = 500)
    private String url;

    @Column(nullable = false, length = 100)
    private String segredo;

    @Column(name = "atualizado_por", nullable = false)
    private UUID atualizadoPor;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    public WebhookCompanhia(UUID companhiaId, String url, String segredo, UUID usuarioId, Instant agora) {
        this.companhiaId = companhiaId;
        this.url = url;
        this.segredo = segredo;
        this.atualizadoPor = usuarioId;
        this.atualizadoEm = agora;
    }

    /** Troca so o endereco; o segredo continua o mesmo para o sistema da companhia nao precisar mudar. */
    public void trocarUrl(String url, UUID usuarioId, Instant agora) {
        this.url = url;
        this.atualizadoPor = usuarioId;
        this.atualizadoEm = agora;
    }

    public void trocarSegredo(String segredo, UUID usuarioId, Instant agora) {
        this.segredo = segredo;
        this.atualizadoPor = usuarioId;
        this.atualizadoEm = agora;
    }
}
