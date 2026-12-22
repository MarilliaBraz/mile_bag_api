package com.marillia.milebag.business.integracao.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.marillia.milebag.business.integracao.model.ChaveApiCompanhia;

public interface ChaveApiCompanhiaRepository extends JpaRepository<ChaveApiCompanhia, UUID> {

    Optional<ChaveApiCompanhia> findByPrefixo(String prefixo);

    List<ChaveApiCompanhia> findByCompanhiaIdOrderByCriadaEmDesc(UUID companhiaId);

    Optional<ChaveApiCompanhia> findByIdAndCompanhiaId(UUID id, UUID companhiaId);

    long countByCompanhiaIdAndRevogadaEmIsNull(UUID companhiaId);
}
