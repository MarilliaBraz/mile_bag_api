package com.marillia.milebag.business.encaminhamento.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.marillia.milebag.business.encaminhamento.model.EncaminhamentoEntrega;
import com.marillia.milebag.business.encaminhamento.model.EtapaEntrega;
import com.marillia.milebag.business.encaminhamento.model.OrigemEncaminhamento;

/** Sem RLS (V45): toda consulta recebe a companhia do token. */
public interface EncaminhamentoEntregaRepository extends JpaRepository<EncaminhamentoEntrega, UUID> {

    Optional<EncaminhamentoEntrega> findByBagagemIdAndCompanhiaIdAndEtapaNot(UUID bagagemId, UUID companhiaId, EtapaEntrega etapa);

    /** V68: so os encaminhamentos do painel, os mesmos que a lista do painel mostra (a integracao fica de fora). */
    @Query("SELECT count(e) FROM EncaminhamentoEntrega e WHERE e.companhiaId = :companhiaId AND e.etapa IN :etapas"
            + " AND e.origem = com.marillia.milebag.business.encaminhamento.model.OrigemEncaminhamento.PAINEL")
    long countByCompanhiaIdAndEtapaIn(@Param("companhiaId") UUID companhiaId, @Param("etapas") Collection<EtapaEntrega> etapas);

    /**
     * Painel de atividades: bagagens registradas da companhia (a RLS de bagagem_encontrada ja filtra) sem encaminhamento
     * ativo - as que ainda esperam ser mandadas para uma empresa de entrega.
     */
    @Query(value = """
            SELECT count(*) FROM bagagem_encontrada b
            WHERE b.situacao = 'REGISTRADA'
              AND NOT EXISTS (SELECT 1 FROM encaminhamento_entrega e
                              WHERE e.bagagem_id = b.id AND e.companhia_id = :companhiaId AND e.etapa <> 'CANCELADO')
            """, nativeQuery = true)
    long contarRegistradasSemEncaminhamento(@Param("companhiaId") UUID companhiaId);

    /** V68: o processo enviado pela integracao, ainda ativo (um por companhia, indice unico da V68). */
    Optional<EncaminhamentoEntrega> findFirstByCompanhiaIdAndNumeroProcessoAndOrigemAndEtapaNot(
            UUID companhiaId, String numeroProcesso, OrigemEncaminhamento origem, EtapaEntrega etapa);

    /** V68: o ultimo processo da integracao com este numero, ativo ou cancelado - para a consulta da situacao. */
    Optional<EncaminhamentoEntrega> findFirstByCompanhiaIdAndNumeroProcessoAndOrigemOrderByEncaminhadoEmDesc(
            UUID companhiaId, String numeroProcesso, OrigemEncaminhamento origem);

    /** V68: processos da integracao cuja etapa mudou desde o ultimo aviso e que ja podem ser avisados de novo. */
    /** No maximo {@code porCompanhia} de cada companhia, para uma companhia com muitos avisos nao ocupar o ciclo. */
    @Query(value = """
            SELECT * FROM (
                SELECT e.*, row_number() OVER (PARTITION BY e.companhia_id ORDER BY e.atualizado_em) AS ordem_companhia
                FROM encaminhamento_entrega e
                WHERE e.origem = 'INTEGRACAO' AND e.etapa_avisada IS DISTINCT FROM e.etapa
                  AND e.aviso_tentativas < :maximoTentativas
                  AND (e.aviso_proximo_em IS NULL OR e.aviso_proximo_em <= :agora)
                  AND EXISTS (SELECT 1 FROM webhook_companhia w WHERE w.companhia_id = e.companhia_id)
            ) pendentes
            WHERE ordem_companhia <= :porCompanhia
            ORDER BY atualizado_em
            LIMIT :limite
            """, nativeQuery = true)
    List<EncaminhamentoEntrega> avisosPendentes(@Param("agora") Instant agora, @Param("maximoTentativas") int maximoTentativas,
            @Param("porCompanhia") int porCompanhia, @Param("limite") int limite);

    /** O endereco da companhia falhou: os outros avisos dela que ja venceram esperam junto, sem gastar tentativa. */
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE encaminhamento_entrega SET aviso_proximo_em = :proxima
            WHERE companhia_id = :companhiaId AND origem = 'INTEGRACAO' AND etapa_avisada IS DISTINCT FROM etapa
              AND (aviso_proximo_em IS NULL OR aviso_proximo_em < :proxima)
            """, nativeQuery = true)
    int adiarAvisosDaCompanhia(@Param("companhiaId") UUID companhiaId, @Param("proxima") Instant proxima);

    /** V68: o aviso da etapa enviada chegou; so os campos do aviso mudam (a etapa e dos gatilhos). */
    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE encaminhamento_entrega SET etapa_avisada = :enviada, aviso_tentativas = 0, aviso_proximo_em = NULL
            WHERE id = :id
            """, nativeQuery = true)
    int registrarAvisoEntregue(@Param("id") UUID id, @Param("enviada") String enviada);

    @Modifying(clearAutomatically = true)
    @Query(value = """
            UPDATE encaminhamento_entrega SET aviso_tentativas = aviso_tentativas + 1, aviso_proximo_em = :proxima
            WHERE id = :id
            """, nativeQuery = true)
    int registrarAvisoFalhou(@Param("id") UUID id, @Param("proxima") Instant proxima);

    List<EncaminhamentoEntrega> findByBagagemIdInAndCompanhiaIdAndEtapaNot(Collection<UUID> bagagemIds, UUID companhiaId, EtapaEntrega etapa);
}
