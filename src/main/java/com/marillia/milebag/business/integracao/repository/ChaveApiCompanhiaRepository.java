package com.marillia.milebag.business.integracao.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.marillia.milebag.business.integracao.model.ChaveApiCompanhia;

public interface ChaveApiCompanhiaRepository extends JpaRepository<ChaveApiCompanhia, UUID> {

    Optional<ChaveApiCompanhia> findByPrefixo(String prefixo);

    List<ChaveApiCompanhia> findByCompanhiaIdOrderByCriadaEmDesc(UUID companhiaId);

    Optional<ChaveApiCompanhia> findByIdAndCompanhiaId(UUID id, UUID companhiaId);

    long countByCompanhiaIdAndRevogadaEmIsNull(UUID companhiaId);

    /** So o ultimo uso: um save da entidade lida antes poderia desfazer uma revogacao feita no meio. */
    @Modifying
    @Transactional
    @Query("UPDATE ChaveApiCompanhia c SET c.ultimoUsoEm = :agora WHERE c.id = :id AND (c.ultimoUsoEm IS NULL OR c.ultimoUsoEm < :limite)")
    int registrarUso(@Param("id") UUID id, @Param("agora") Instant agora, @Param("limite") Instant limite);
}
