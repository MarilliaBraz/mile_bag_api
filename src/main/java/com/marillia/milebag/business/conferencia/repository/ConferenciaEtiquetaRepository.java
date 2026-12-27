package com.marillia.milebag.business.conferencia.repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.marillia.milebag.business.conferencia.model.ConferenciaEtiqueta;

public interface ConferenciaEtiquetaRepository extends JpaRepository<ConferenciaEtiqueta, UUID> {

    List<ConferenciaEtiqueta> findByEntregaIdOrderByDataHoraAsc(UUID entregaId);

    /** Entregas com alguma etiqueta divergente; a retirada descartada (dispensa, cancelamento) nao conta. */
    @Query(value = """
            SELECT DISTINCT c.entrega_id FROM conferencia_etiqueta c LEFT JOIN retirada_bagagem r ON r.id = c.retirada_id
            WHERE c.entrega_id IN (:entregaIds) AND c.resultado = 'DIVERGENTE' AND r.descartada_em IS NULL
            """, nativeQuery = true)
    List<UUID> entregasComDivergencia(@Param("entregaIds") Collection<UUID> entregaIds);
}
