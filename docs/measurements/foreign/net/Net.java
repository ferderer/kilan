package net;

import java.io.IOException;
import java.net.ConnectException;
import java.net.Socket;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

final class Net {

    static final class Refused extends Exception { Refused(Exception e) { super(e.getMessage()); } }
    static final class UnknownHost extends Exception { UnknownHost(Exception e) { super(e.getMessage()); } }
    static final class Interrupted extends Exception { Interrupted(Exception e) { super(e.getMessage()); } }

    private static final ConcurrentHashMap<Long, Socket> OPEN = new ConcurrentHashMap<>();
    private static final AtomicLong NEXT = new AtomicLong();

    static long open(String host, long port) throws Refused, UnknownHost, Interrupted {
        try {
            long handle = NEXT.incrementAndGet();
            OPEN.put(handle, new Socket(host, (int) port));
            return handle;
        } catch (ConnectException e) {
            throw new Refused(e);
        } catch (UnknownHostException e) {
            throw new UnknownHost(e);
        } catch (IOException e) {
            throw new Interrupted(e);
        }
    }

    static void send(long connection, byte[] bytes) throws Interrupted {
        try {
            OPEN.get(connection).getOutputStream().write(bytes);
        } catch (IOException e) {
            throw new Interrupted(e);
        }
    }

    static byte[] receive(long connection) throws Interrupted {
        try {
            byte[] piece = new byte[8192];
            int length = OPEN.get(connection).getInputStream().read(piece);
            return Arrays.copyOf(piece, Math.max(length, 0));
        } catch (IOException e) {
            throw new Interrupted(e);
        }
    }

    static void close(long connection) {
        try (Socket socket = OPEN.remove(connection)) {
        } catch (IOException e) {
            // There is nothing that the program could do
        }
    }
}
