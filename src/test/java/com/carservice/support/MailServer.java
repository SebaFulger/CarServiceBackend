package com.carservice.support;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Speaks enough SMTP to take an email, and keeps it. */
public final class MailServer implements AutoCloseable {

    private final List<Mail> received = new CopyOnWriteArrayList<>();
    private final int port;
    private ServerSocket socket;

    /** @param recipient as in the envelope */
    public record Mail(String recipient, String from, String subject, String contentType, String text) {}

    public MailServer() {
        socket = open(0);
        port = socket.getLocalPort();
        listen();
    }

    public int port() {
        return port;
    }

    /** Everything so far, the oldest first. */
    public List<Mail> received() {
        return received;
    }

    /** From now on nobody answers, until {@link #comeBack}. */
    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void comeBack() {
        socket = open(port);
        listen();
    }

    private static ServerSocket open(int port) {
        try {
            return new ServerSocket(port, 50, InetAddress.getLoopbackAddress());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void listen() {
        ServerSocket open = socket;
        Thread.ofVirtual().start(() -> {
            while (true) {
                try {
                    Socket client = open.accept();
                    Thread.ofVirtual().start(() -> talkTo(client));
                } catch (IOException e) {
                    return;
                }
            }
        });
    }

    private void talkTo(Socket client) {
        try (client;
                var in = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))) {
            say(client, "220 ready");
            String recipient = null;
            for (String line = in.readLine(); line != null; line = in.readLine()) {
                if (line.startsWith("RCPT TO:")) {
                    recipient = line.substring(line.indexOf('<') + 1, line.lastIndexOf('>'));
                    say(client, "250 ok");
                } else if (line.equals("DATA")) {
                    say(client, "354 go on");
                    received.add(read(recipient, in));
                    say(client, "250 ok");
                } else if (line.equals("QUIT")) {
                    say(client, "221 bye");
                    return;
                } else {
                    say(client, "250 ok");
                }
            }
        } catch (IOException | MessagingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Mail read(String recipient, BufferedReader in) throws IOException, MessagingException {
        var content = new StringBuilder();
        for (String line = in.readLine(); !line.equals("."); line = in.readLine()) {
            content.append(line.startsWith("..") ? line.substring(1) : line).append("\r\n");
        }
        var message = new MimeMessage(
                null, new ByteArrayInputStream(content.toString().getBytes(StandardCharsets.UTF_8)));
        return new Mail(
                recipient,
                message.getFrom()[0].toString(),
                message.getSubject(),
                message.getContentType(),
                message.getContent().toString().replace("\r\n", "\n"));
    }

    private static void say(Socket client, String line) throws IOException {
        client.getOutputStream().write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
    }
}
