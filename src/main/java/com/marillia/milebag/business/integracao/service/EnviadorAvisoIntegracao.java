package com.marillia.milebag.business.integracao.service;

import org.springframework.beans.factory.annotation.Autowired;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.marillia.milebag.business.encaminhamento.model.ProcessoIntegracao;
import com.marillia.milebag.business.integracao.model.WebhookCompanhia;
import com.marillia.milebag.core.exception.RegraNegocioException;

/**
 * V68: envia um aviso de mudanca de etapa ao endereco da companhia. O corpo e assinado com HMAC-SHA256 do segredo da
 * companhia sobre {@code <t>.<corpo>}, no cabecalho {@code X-Milebag-Assinatura: t=<segundos>,v1=<hex>} - o sistema da
 * companhia confere a assinatura e recusa avisos velhos (o {@code t}). Redirecionamentos nao sao seguidos.
 */
@Component
public class EnviadorAvisoIntegracao {

    private static final Logger log = LoggerFactory.getLogger(EnviadorAvisoIntegracao.class);
    static final String EVENTO = "processo.etapa";
    private static final Duration TEMPO_CONEXAO = Duration.ofSeconds(5);
    private static final Duration TEMPO_RESPOSTA = Duration.ofSeconds(10);
    private static final Duration PRAZO_TOTAL = Duration.ofSeconds(15);

    /** Envio HTTP; trocado nos testes. */
    interface Transporte {
        int enviar(HttpRequest requisicao) throws IOException, InterruptedException;
    }

    private final ObjectMapper json;
    private final Transporte transporte;
    private final EnderecoAviso.Resolvedor resolvedor;

    @Autowired
    public EnviadorAvisoIntegracao(ObjectMapper json) {
        this(json, padrao(), EnderecoAviso.DNS);
    }

    EnviadorAvisoIntegracao(ObjectMapper json, Transporte transporte, EnderecoAviso.Resolvedor resolvedor) {
        this.json = json;
        this.transporte = transporte;
        this.resolvedor = resolvedor;
    }

    /** @return verdadeiro se o sistema da companhia respondeu 2xx. */
    public boolean enviar(WebhookCompanhia webhook, ProcessoIntegracao processo) {
        URI destino = URI.create(webhook.getUrl());
        try {
            EnderecoAviso.conferirDestino(destino.getHost(), resolvedor);
        } catch (RegraNegocioException e) {
            log.warn("Aviso do processo {} nao enviado: {}", processo.numeroProcesso(), e.getMessage());
            return false;
        }
        String idAviso = UUID.randomUUID().toString();
        String corpo = corpo(idAviso, processo);
        long t = Instant.now().getEpochSecond();
        HttpRequest requisicao = HttpRequest.newBuilder(destino)
                .timeout(TEMPO_RESPOSTA)
                .header("Content-Type", "application/json")
                .header("User-Agent", "Milebag-Avisos/1")
                .header("X-Milebag-Evento", EVENTO)
                .header("X-Milebag-Aviso-Id", idAviso)
                .header("X-Milebag-Assinatura", "t=" + t + ",v1=" + assinar(webhook.getSegredo(), t + "." + corpo))
                .POST(HttpRequest.BodyPublishers.ofString(corpo, StandardCharsets.UTF_8))
                .build();
        try {
            int status = transporte.enviar(requisicao);
            if (status >= 200 && status < 300) {
                return true;
            }
            log.warn("Aviso do processo {} recusado pelo sistema da companhia: HTTP {}.", processo.numeroProcesso(), status);
        } catch (IOException e) {
            log.warn("Aviso do processo {} falhou: {}", processo.numeroProcesso(), e.getClass().getSimpleName());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    String corpo(String idAviso, ProcessoIntegracao processo) {
        Map<String, Object> corpo = new LinkedHashMap<>();
        corpo.put("id", idAviso);
        corpo.put("evento", EVENTO);
        corpo.put("enviadoEm", Instant.now());
        corpo.put("processo", processo);
        try {
            return json.writeValueAsString(corpo);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Aviso sem JSON.", e);
        }
    }

    static String assinar(String segredo, String conteudo) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(conteudo.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC-SHA256 indisponivel.", e);
        }
    }

    /**
     * Prazo total por aviso (conexao, envio e resposta): o corpo da resposta nunca e lido - o fluxo e fechado assim que
     * o status chega - para um servidor lento nao segurar o agendador e atrasar os avisos das outras companhias.
     */
    private static Transporte padrao() {
        HttpClient cliente = HttpClient.newBuilder()
                .connectTimeout(TEMPO_CONEXAO)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        return requisicao -> {
            CompletableFuture<HttpResponse<InputStream>> resposta = cliente.sendAsync(requisicao, HttpResponse.BodyHandlers.ofInputStream());
            try {
                HttpResponse<InputStream> recebida = resposta.get(PRAZO_TOTAL.toMillis(), TimeUnit.MILLISECONDS);
                recebida.body().close();
                return recebida.statusCode();
            } catch (TimeoutException e) {
                resposta.cancel(true);
                throw new IOException("Prazo do aviso esgotado.", e);
            } catch (ExecutionException e) {
                throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
            }
        };
    }
}
