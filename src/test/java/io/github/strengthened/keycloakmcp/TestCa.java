package io.github.strengthened.keycloakmcp;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A test CA and a {@code localhost} server certificate it signed, made with {@code keytool} in {@code dir} once per
 * JVM: {@code ca.pem} for trust stores, and {@code server.p12} (PKCS12, holding the server key and chain) for servers.
 */
public record TestCa(Path dir, String password) {

    private static final Set<Path> MADE = new HashSet<>();

    /** The CA in {@code dir}, after making it and the server certificate unless this JVM already did. */
    public static synchronized TestCa in(Path dir, String name, String password) throws IOException {
        TestCa ca = new TestCa(dir, password);
        if (MADE.add(dir.toAbsolutePath())) {
            Files.createDirectories(dir);
            for (String file : List.of("ca.p12", "ca.pem", "server.p12", "server.csr", "server.pem")) {
                Files.deleteIfExists(dir.resolve(file));
            }
            String caStore = "-keystore ca.p12 -storetype PKCS12 -storepass " + password;
            String server = "-keystore server.p12 -storetype PKCS12 -storepass " + password;
            ca.keytool("-genkeypair -alias ca -keyalg EC -dname CN=" + name + " -ext bc:c -validity 2 " + caStore);
            ca.keytool("-exportcert -rfc -alias ca -file ca.pem " + caStore);
            ca.keytool("-genkeypair -alias server -keyalg EC -dname CN=localhost -validity 2 " + server);
            ca.keytool("-certreq -alias server -file server.csr " + server);
            ca.keytool("-gencert -rfc -alias ca -infile server.csr -outfile server.pem -validity 2"
                    + " -ext SAN=dns:localhost,ip:127.0.0.1 -ext EKU=serverAuth " + caStore);
            ca.keytool("-importcert -noprompt -alias ca -file ca.pem " + server);
            ca.keytool("-importcert -alias server -file server.pem " + server);
        }
        return ca;
    }

    /** The PEM file of the CA certificate. */
    public Path caPem() {
        return dir.resolve("ca.pem");
    }

    /** The PKCS12 store with the server key and its chain, protected by {@link #password()}. */
    public Path serverStore() {
        return dir.resolve("server.p12");
    }

    private void keytool(String arguments) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(List.of(arguments.split(" ")));
        try {
            Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (process.waitFor() != 0) {
                throw new IOException("keytool " + arguments + " failed: " + output);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("keytool interrupted", e);
        }
    }
}
