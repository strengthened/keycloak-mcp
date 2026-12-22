package io.github.strengthened.keycloakmcp.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.github.strengthened.keycloakmcp.model.CertificateFormat;
import io.quarkiverse.mcp.server.ToolCallException;

/**
 * Turns a certificate or key text into the bytes sent to Keycloak. Nothing the caller wrote is passed on as it is: the
 * text must be wholly the declared public format, and what is sent is re-encoded from what was read, so a private key
 * cannot travel along.
 */
final class KeyMaterial {

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

    /** The members of a public JWK; a JWKS is rebuilt from these alone. */
    private static final List<String> PUBLIC_MEMBERS = List.of("kty", "use", "key_ops", "alg", "kid", "crv", "n", "e",
            "x", "y", "pub", "x5c", "x5t", "x5t#S256");
    /** Members that hold a private key or a shared secret. */
    private static final Set<String> SECRET_MEMBERS = Set.of("d", "p", "q", "dp", "dq", "qi", "oth", "k", "priv");
    private static final List<String> PUBLIC_KEY_ALGORITHMS = List.of("RSA", "EC", "EdDSA", "RSASSA-PSS", "DSA");

    private KeyMaterial() {
    }

    static byte[] publicOnly(CertificateFormat format, String content) {
        if (content.toUpperCase(Locale.ROOT).contains("PRIVATE KEY")) {
            throw privateKey();
        }
        return switch (format) {
            case CERTIFICATE_PEM -> certificate(content);
            case PUBLIC_KEY_PEM -> publicKey(content);
            case JWKS -> jwks(content);
        };
    }

    private static byte[] certificate(String content) {
        String refusal = "The content is not one X.509 certificate in PEM form.";
        byte[] der = der("CERTIFICATE", content, refusal);
        try {
            byte[] read = CertificateFactory.getInstance("X.509")
                    .generateCertificate(new ByteArrayInputStream(der)).getEncoded();
            if (Arrays.equals(read, der)) {
                return pem("CERTIFICATE", read);
            }
        } catch (GeneralSecurityException e) {
            // refused below
        }
        throw refused(refusal);
    }

    private static byte[] publicKey(String content) {
        String refusal = "The content is not one public key in PEM form.";
        byte[] der = der("PUBLIC KEY", content, refusal);
        for (String algorithm : PUBLIC_KEY_ALGORITHMS) {
            try {
                PublicKey key = KeyFactory.getInstance(algorithm).generatePublic(new X509EncodedKeySpec(der));
                if (Arrays.equals(key.getEncoded(), der)) {
                    return pem("PUBLIC KEY", key.getEncoded());
                }
            } catch (GeneralSecurityException e) {
                // try the next algorithm
            }
        }
        throw refused(refusal);
    }

    /** The bytes of a single PEM block of {@code type}, or of bare base64. */
    private static byte[] der(String type, String content, String refusal) {
        Matcher block = Pattern.compile("(-----BEGIN " + type + "-----)?([A-Za-z0-9+/=\\s]+)(-----END " + type
                + "-----)?").matcher(content.strip());
        if (block.matches() && (block.group(1) == null) == (block.group(3) == null)) {
            try {
                return Base64.getDecoder().decode(block.group(2).replaceAll("\\s", ""));
            } catch (IllegalArgumentException e) {
                // refused below
            }
        }
        throw refused(refusal);
    }

    private static byte[] pem(String type, byte[] der) {
        return ("-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(der)
                + "\n-----END " + type + "-----\n").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] jwks(String content) {
        String refusal = "The content is not a JSON Web Key Set.";
        try {
            JsonNode keys = JSON.readTree(content).path("keys");
            if (!keys.isArray() || keys.isEmpty()) {
                throw refused(refusal);
            }
            ObjectNode set = JSON.createObjectNode();
            ArrayNode rebuilt = set.putArray("keys");
            for (JsonNode key : keys) {
                if (!key.isObject()) {
                    throw refused(refusal);
                }
                if (SECRET_MEMBERS.stream().anyMatch(key::has)) {
                    throw privateKey();
                }
                ObjectNode copy = rebuilt.addObject();
                for (String member : PUBLIC_MEMBERS) {
                    if (key.has(member)) {
                        copy.set(member, publicMember(member, key.get(member), refusal));
                    }
                }
            }
            return JSON.writeValueAsBytes(set);
        } catch (IOException e) {
            throw refused(refusal);
        }
    }

    /** A member's value: text, or for {@code key_ops} and {@code x5c} an array of texts. */
    private static JsonNode publicMember(String member, JsonNode value, String refusal) {
        boolean list = member.equals("key_ops") || member.equals("x5c");
        if (list ? !value.isArray() : !value.isTextual()) {
            throw refused(refusal);
        }
        if (list) {
            for (JsonNode item : value) {
                if (!item.isTextual()) {
                    throw refused(refusal);
                }
                if (member.equals("x5c")) {
                    certificate(item.asText());
                }
            }
        }
        return value;
    }

    private static ToolCallException privateKey() {
        return new ToolCallException("The content holds a private key, which is never sent to Keycloak. Give the"
                + " certificate or the public key only.");
    }

    private static ToolCallException refused(String reason) {
        return new ToolCallException(reason + " Nothing was sent to Keycloak.");
    }
}
