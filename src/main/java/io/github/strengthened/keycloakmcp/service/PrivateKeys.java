package io.github.strengthened.keycloakmcp.service;

import java.io.IOException;
import java.util.Base64;
import java.util.Locale;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Recognizes private and secret key material in a text, so it is never sent on. */
final class PrivateKeys {

    private static final ObjectMapper JSON = new ObjectMapper();

    private PrivateKeys() {
    }

    static boolean in(String content) {
        return content.toUpperCase(Locale.ROOT).contains("PRIVATE KEY") || jwkSecretIn(content)
                || bareDerPrivateKey(content);
    }

    /** A JWK's {@code d} is its private part, {@code k} a symmetric secret. */
    private static boolean jwkSecretIn(String content) {
        try {
            JsonNode json = JSON.readTree(content);
            return json != null && (!json.findValues("d").isEmpty() || !json.findValues("k").isEmpty());
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Base64 without PEM headers. A private key's DER is a sequence that starts with a version integer; a certificate
     * and a public key start with another sequence.
     */
    private static boolean bareDerPrivateKey(String content) {
        byte[] der;
        try {
            der = Base64.getMimeDecoder().decode(content.replaceAll("-----[^-]*-----", ""));
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (der.length < 3 || der[0] != 0x30) {
            return false;
        }
        int lengthBytes = (der[1] & 0x80) == 0 ? 0 : der[1] & 0x7f;
        int first = 2 + lengthBytes;
        return first < der.length && der[first] == 0x02;
    }
}
