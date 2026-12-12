package io.github.strengthened.keycloakmcp;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Writer;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * An SMTP server that accepts every message and keeps it, for Keycloak's emails in tests. It listens on every
 * interface, because Keycloak runs in a container; {@link #host()} is the name the container reaches it by.
 */
public final class FakeSmtp implements AutoCloseable {

    /** One received message: the {@code RCPT TO} addresses and the data, with quoted-printable soft breaks joined. */
    public record Message(List<String> recipients, String data) {
    }

    private final ServerSocket server;
    private final List<Message> messages = new CopyOnWriteArrayList<>();

    public FakeSmtp() throws IOException {
        server = new ServerSocket(0);
        Thread.ofVirtual().start(this::serve);
    }

    public int port() {
        return server.getLocalPort();
    }

    /**
     * The host as containers see it: the {@code docker0} address on a Linux Docker host, else
     * {@code host.docker.internal}, which Docker Desktop and Lima define.
     */
    public static String host() throws SocketException {
        NetworkInterface docker0 = NetworkInterface.getByName("docker0");
        if (docker0 != null) {
            return docker0.inetAddresses().filter(Inet4Address.class::isInstance).findFirst()
                    .map(InetAddress::getHostAddress).orElse("host.docker.internal");
        }
        return "host.docker.internal";
    }

    public List<Message> messages() {
        return List.copyOf(messages);
    }

    /** The first message, waiting for it up to {@code timeout}. */
    public Message awaitMessage(Duration timeout) throws InterruptedException {
        Instant deadline = Instant.now().plus(timeout);
        while (messages.isEmpty()) {
            if (Instant.now().isAfter(deadline)) {
                throw new AssertionError("no message within " + timeout);
            }
            Thread.sleep(100);
        }
        return messages.getFirst();
    }

    @Override
    public void close() throws IOException {
        server.close();
    }

    private void serve() {
        while (!server.isClosed()) {
            try {
                Socket socket = server.accept();
                Thread.ofVirtual().start(() -> session(socket));
            } catch (IOException e) {
                return;
            }
        }
    }

    private void session(Socket socket) {
        try (socket;
                BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                Writer out = new java.io.OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)) {
            reply(out, "220 fake-smtp");
            List<String> recipients = new ArrayList<>();
            String line;
            while ((line = in.readLine()) != null) {
                String command = line.length() >= 4 ? line.substring(0, 4).toUpperCase() : line.toUpperCase();
                switch (command) {
                    case "RCPT" -> {
                        recipients.add(line.substring(line.indexOf(':') + 1).trim());
                        reply(out, "250 ok");
                    }
                    case "DATA" -> {
                        reply(out, "354 end with .");
                        StringBuilder data = new StringBuilder();
                        while ((line = in.readLine()) != null && !line.equals(".")) {
                            data.append(line).append('\n');
                        }
                        messages.add(new Message(List.copyOf(recipients), data.toString().replace("=\n", "")));
                        recipients.clear();
                        reply(out, "250 queued");
                    }
                    case "QUIT" -> {
                        reply(out, "221 bye");
                        return;
                    }
                    default -> reply(out, "250 ok");
                }
            }
        } catch (IOException e) {
            // the client hung up
        }
    }

    private static void reply(Writer out, String line) throws IOException {
        out.write(line + "\r\n");
        out.flush();
    }
}
