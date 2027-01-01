package top.luotiany1.mcqq.crossplay;

import java.io.*;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;

/** Shares LuoMaster's host-wide admission slots with BungeeCord. */
final class Legacy17Admission implements Closeable {
    private final Process child;
    private final InputStream input;
    private final OutputStream output;
    private final Map<Integer, Socket> active = new HashMap<>();
    private boolean failed;

    Legacy17Admission(String executable) throws IOException {
        child = new ProcessBuilder(executable).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        input = child.getInputStream();
        output = child.getOutputStream();
        if (exchange(255) != 20) {
            close();
            throw new IOException("Invalid LuoMaster admission child");
        }
        Thread watcher = new Thread(() -> {
            try { child.waitFor(); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            fail();
        }, "ForgeMaster-17-LuoMaster");
        watcher.setDaemon(true);
        watcher.start();
    }

    private int exchange(int operation) throws IOException {
        output.write(operation);
        output.flush();
        int result = input.read();
        if (result < 0) throw new EOFException("LuoMaster admission child exited");
        return result;
    }

    synchronized int acquire(Socket socket) throws IOException {
        if (failed) throw new IOException("LuoMaster admission unavailable");
        try {
            int slot = exchange(0);
            if (slot < 1 || slot > 20) throw new IOException("LuoMaster group is full");
            active.put(slot, socket);
            return slot;
        } catch (EOFException error) {
            fail();
            throw error;
        }
    }

    synchronized void release(int slot) {
        if (active.remove(slot) == null || failed) return;
        try {
            if (exchange(slot) != slot) fail();
        } catch (IOException error) { fail(); }
    }

    private synchronized void fail() {
        failed = true;
        for (Socket socket : active.values()) Legacy17Tunnel.close(socket);
        active.clear();
        child.destroy();
    }

    public void close() { fail(); }
}
