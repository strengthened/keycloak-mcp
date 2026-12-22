package io.github.strengthened.keycloakmcp.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import io.github.strengthened.keycloakmcp.model.CertificateFormat;
import io.quarkiverse.mcp.server.ToolCallException;

class KeyMaterialTest {

    static String sent(String jwks) {
        return new String(KeyMaterial.publicOnly(CertificateFormat.JWKS, jwks), StandardCharsets.UTF_8);
    }

    @Test
    void sendsOnlyThePublicMembersOfAJwks() {
        assertEquals("{\"keys\":[{\"kty\":\"RSA\",\"kid\":\"a\",\"n\":\"AQAB\",\"e\":\"AQAB\"}]}",
                sent("{\"extra\":{\"d\":\"AQAB\"},\"keys\":[{\"kty\":\"RSA\",\"n\":\"AQAB\",\"e\":\"AQAB\","
                        + "\"kid\":\"a\",\"x5u\":\"https://idp.example/x\",\"note\":\"MIIEvQIBADAN\"}]}"));
    }

    @Test
    void refusesAJwksThatCouldCarryMoreThanItDeclares() {
        for (String jwks : new String[] { "{\"keys\":[{\"kty\":\"RSA\"}],\"keys\":[{\"kty\":\"RSA\"}]}",
                "{\"keys\":[{\"kty\":\"RSA\",\"kid\":{\"d\":\"AQAB\"}}]}",
                "{\"keys\":[{\"kty\":\"RSA\",\"x5c\":[\"MIIEvQIBADAN\"]}]}",
                "{\"keys\":[{\"kty\":\"RSA\",\"p\":\"AQAB\"}]}", "{\"keys\":[]}",
                "{\"keys\":[{\"kty\":\"RSA\"}]} {\"d\":\"AQAB\"}" }) {
            assertThrows(ToolCallException.class, () -> sent(jwks), jwks);
        }
    }
}
