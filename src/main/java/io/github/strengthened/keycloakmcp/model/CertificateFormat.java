package io.github.strengthened.keycloakmcp.model;

/** What a certificate or key text is; {@code keycloakName} is the upload's {@code keystoreFormat}. */
public enum CertificateFormat {
    CERTIFICATE_PEM("Certificate PEM"),
    PUBLIC_KEY_PEM("Public Key PEM"),
    JWKS("JSON Web Key Set");

    private final String keycloakName;

    CertificateFormat(String keycloakName) {
        this.keycloakName = keycloakName;
    }

    public String keycloakName() {
        return keycloakName;
    }
}
