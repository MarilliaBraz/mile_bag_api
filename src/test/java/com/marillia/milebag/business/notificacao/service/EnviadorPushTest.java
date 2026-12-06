package com.marillia.milebag.business.notificacao.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Base64;

import org.apache.http.client.methods.HttpPost;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.interfaces.ECPrivateKey;
import org.bouncycastle.jce.interfaces.ECPublicKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.jose4j.jws.JsonWebSignature;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.marillia.milebag.core.config.PushProperties;

import nl.martijndwars.webpush.Encoding;
import nl.martijndwars.webpush.Notification;
import nl.martijndwars.webpush.PushService;
import nl.martijndwars.webpush.Subscription;
import nl.martijndwars.webpush.Utils;

/**
 * Garante que o Web Push continua montando a mensagem cifrada e a assinatura VAPID depois da troca de versoes do
 * BouncyCastle e do jose4j e da retirada do async-http-client (revisao de seguranca 2026-12). Nao usa a rede.
 */
class EnviadorPushTest {

    private static final Base64.Encoder BASE64URL = Base64.getUrlEncoder().withoutPadding();

    @BeforeAll
    static void provedor() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    private static KeyPair parDeChaves() throws Exception {
        KeyPairGenerator gerador = KeyPairGenerator.getInstance("ECDH", BouncyCastleProvider.PROVIDER_NAME);
        gerador.initialize(ECNamedCurveTable.getParameterSpec("prime256v1"));
        return gerador.generateKeyPair();
    }

    private static String publica(KeyPair par) {
        return BASE64URL.encodeToString(Utils.encode((ECPublicKey) par.getPublic()));
    }

    private static String privada(KeyPair par) {
        return BASE64URL.encodeToString(Utils.encode((ECPrivateKey) par.getPrivate()));
    }

    @Test
    void comChavesVapidValidasFicaHabilitado() throws Exception {
        KeyPair vapid = parDeChaves();

        EnviadorPush enviador = new EnviadorPush(new PushProperties(publica(vapid), privada(vapid), "mailto:teste@exemplo.com"));

        assertThat(enviador.habilitado()).isTrue();
        assertThat(enviador.chavePublica()).isEqualTo(publica(vapid));
    }

    @Test
    void semChavesFicaDesligado() {
        EnviadorPush enviador = new EnviadorPush(new PushProperties(null, null, null));

        assertThat(enviador.habilitado()).isFalse();
        assertThat(enviador.chavePublica()).isNull();
    }

    @Test
    void montaAMensagemCifradaComAssinaturaVapidVerificavel() throws Exception {
        KeyPair vapid = parDeChaves();
        KeyPair navegador = parDeChaves();
        byte[] auth = new byte[16];
        new SecureRandom().nextBytes(auth);
        Subscription destino = new Subscription("https://push.exemplo.com/envio/abc",
                new Subscription.Keys(publica(navegador), BASE64URL.encodeToString(auth)));
        PushService servico = new PushService(publica(vapid), privada(vapid), "mailto:teste@exemplo.com");

        HttpPost post = servico.preparePost(new Notification(destino, "{\"titulo\":\"BDO novo\"}"), Encoding.AES128GCM);

        assertThat(post.getFirstHeader("Content-Encoding").getValue()).isEqualTo("aes128gcm");
        assertThat(post.getEntity().getContentLength()).isPositive();
        String autorizacao = post.getFirstHeader("Authorization").getValue();
        assertThat(autorizacao).startsWith("vapid t=");
        String jwt = autorizacao.substring("vapid t=".length(), autorizacao.indexOf(','));
        JsonWebSignature assinatura = new JsonWebSignature();
        assinatura.setCompactSerialization(jwt);
        assinatura.setKey(vapid.getPublic());
        assertThat(assinatura.verifySignature()).isTrue();
        assertThat(assinatura.getPayload()).contains("https://push.exemplo.com", "mailto:teste@exemplo.com");
    }
}
