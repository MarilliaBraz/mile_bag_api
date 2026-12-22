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

/** V68: chave de API do sistema da companhia aerea. So o resumo (SHA-256) da chave inteira e guardado. */
@Entity
@Table(name = "chave_api_companhia")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChaveApiCompanhia {

    @Id
    private UUID id;

    @Column(name = "companhia_id", nullable = false, updatable = false)
    private UUID companhiaId;

    @Column(nullable = false, length = 100)
    private String nome;

    @Column(nullable = false, updatable = false, length = 20)
    private String prefixo;

    @Column(nullable = false, updatable = false, length = 64)
    private String resumo;

    @Column(name = "criada_por", nullable = false, updatable = false)
    private UUID criadaPor;

    @Column(name = "criada_em", nullable = false, updatable = false)
    private Instant criadaEm;

    @Column(name = "ultimo_uso_em")
    private Instant ultimoUsoEm;

    @Column(name = "revogada_por")
    private UUID revogadaPor;

    @Column(name = "revogada_em")
    private Instant revogadaEm;

    public ChaveApiCompanhia(UUID companhiaId, String nome, String prefixo, String resumo, UUID criadaPor, Instant agora) {
        this.id = UUID.randomUUID();
        this.companhiaId = companhiaId;
        this.nome = nome;
        this.prefixo = prefixo;
        this.resumo = resumo;
        this.criadaPor = criadaPor;
        this.criadaEm = agora;
    }

    public boolean ativa() {
        return revogadaEm == null;
    }

    public void revogar(UUID usuarioId, Instant agora) {
        if (revogadaEm == null) {
            this.revogadaPor = usuarioId;
            this.revogadaEm = agora;
        }
    }

    public void usada(Instant agora) {
        this.ultimoUsoEm = agora;
    }
}
