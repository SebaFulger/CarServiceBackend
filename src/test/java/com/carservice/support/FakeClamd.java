package com.carservice.support;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** Speaks as much of clamd's protocol as we use. It finds a virus in every file that has the text VIRUS in it. */
public final class FakeClamd implements AutoCloseable {

    private static final String COMMAND = "zINSTREAM\0";

    private final ServerSocket server;
    private final AtomicInteger scanned = new AtomicInteger();
    /** Kept, or they would be closed one day. */
    private final List<Socket> ignored = new CopyOnWriteArrayList<>();

    private volatile String fixedAnswer;
    private volatile boolean silent;

    public FakeClamd() {
        try {
            server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Thread.ofVirtual().start(this::listen);
    }

    public int port() {
        return server.getLocalPort();
    }

    public int scanned() {
        return scanned.get();
    }

    /** It takes connections and then neither reads nor answers. */
    public void whileSilent(Runnable work) {
        silent = true;
        try {
            work.run();
        } finally {
            silent = false;
        }
    }

    /** It gives this answer, whatever the file. */
    public void whileAnswering(String answer, Runnable work) {
        fixedAnswer = answer;
        try {
            work.run();
        } finally {
            fixedAnswer = null;
        }
    }

    @Override
    public void close() {
        try {
            server.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void listen() {
        while (true) {
            try {
                Socket client = server.accept();
                if (silent) {
                    ignored.add(client);
                } else {
                    Thread.ofVirtual().start(() -> answer(client));
                }
            } catch (IOException e) {
                return;
            }
        }
    }

    private void answer(Socket client) {
        try (client;
                var in = new DataInputStream(client.getInputStream())) {
            String command = new String(in.readNBytes(COMMAND.length()), StandardCharsets.US_ASCII);
            if (!command.equals(COMMAND)) {
                throw new IllegalStateException("clamd does not know " + command);
            }
            var file = new StringBuilder();
            for (int length = in.readInt(); length > 0; length = in.readInt()) {
                file.append(new String(in.readNBytes(length), StandardCharsets.ISO_8859_1));
            }
            scanned.incrementAndGet();
            String verdict = file.indexOf("VIRUS") < 0 ? "stream: OK" : "stream: Eicar-Test-Signature FOUND";
            String answer = (fixedAnswer == null ? verdict : fixedAnswer) + "\0";
            client.getOutputStream().write(answer.getBytes(StandardCharsets.US_ASCII));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
