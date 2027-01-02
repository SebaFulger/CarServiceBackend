package com.carservice.support;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Speaks enough SMTP to take an email, and keeps it. */
public final class MailServer implements AutoCloseable {

    private final List<Mail> received = new CopyOnWriteArrayList<>();

    /** What an address gets instead of a yes. */
    private final Map<String, String> refusals = new ConcurrentHashMap<>();

    /** The same once it has the text. */
    private final Map<String, String> refusalsOfTheText = new ConcurrentHashMap<>();

    private final Set<String> silentAfterTaking = ConcurrentHashMap.newKeySet();
    private final int port;
    private ServerSocket socket;

    /** @param recipient as in the envelope */
    public record Mail(
            String recipient, String from, String answersTo, String subject, String contentType, String text) {}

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

    /** @param answer to the address, such as {@code 550 5.1.1 unknown} */
    public void refuse(String recipient, String answer) {
        refusals.put(recipient, answer);
    }

    /** Takes the address, and says this to the text. */
    public void refuseText(String recipient, String answer) {
        refusalsOfTheText.put(recipient, answer);
    }

    public void takeAgain(String recipient) {
        refusals.remove(recipient);
        refusalsOfTheText.remove(recipient);
    }

    /** Takes whatever comes for this address, and never says so. */
    public void keepSilentAbout(String recipient) {
        silentAfterTaking.add(recipient);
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
                    say(client, refusals.getOrDefault(recipient, "250 ok"));
                } else if (line.equals("DATA")) {
                    say(client, "354 go on");
                    Mail mail = read(recipient, in);
                    String refusal = refusalsOfTheText.get(recipient);
                    if (refusal != null) {
                        say(client, refusal);
                        continue;
                    }
                    received.add(mail);
                    if (!silentAfterTaking.contains(recipient)) {
                        say(client, "250 ok");
                    }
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
                ((InternetAddress) message.getFrom()[0]).toUnicodeString(),
                ((InternetAddress) message.getReplyTo()[0]).toUnicodeString(),
                message.getSubject(),
                message.getContentType(),
                message.getContent().toString().replace("\r\n", "\n"));
    }

    private static void say(Socket client, String line) throws IOException {
        client.getOutputStream().write((line + "\r\n").getBytes(StandardCharsets.US_ASCII));
    }
}
