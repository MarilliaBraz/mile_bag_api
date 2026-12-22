package com.marillia.milebag.business.integracao.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.marillia.milebag.business.integracao.model.WebhookCompanhia;

public interface WebhookCompanhiaRepository extends JpaRepository<WebhookCompanhia, UUID> {
}
