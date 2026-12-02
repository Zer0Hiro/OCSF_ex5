package ocsf.server;

import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Core OCSF ConnectionToClient class (Java 25 ready).
 * GOLDEN RULE: Do NOT modify this class!
 */
// Server-side representation of ONE connected client. It IS a Thread: its run() loop blocks on
// input.readObject() and forwards every received object to the server's handleMessageFromClient().
public class ConnectionToClient extends Thread {

    private final AbstractServer server;
    private Socket clientSocket;
    private ObjectInputStream input;
    private ObjectOutputStream output;
    private volatile boolean readyToStop;
    // Free-form per-client key/value storage (e.g. "clientId" -> "CLIENT-3"), see setInfo/getInfo.
    private final Map<String, Object> savedInfo = new ConcurrentHashMap<>();

    ConnectionToClient(ThreadGroup group, Socket clientSocket, AbstractServer server) throws IOException {
        super(group, (Runnable) null);
        this.clientSocket = clientSocket;
        this.server = server;

        // 0 = reads never time out: the reader thread waits as long as needed for the next message.
        clientSocket.setSoTimeout(0);
        try {
            // ORDER MATTERS: create + flush the OUTPUT stream first. new ObjectInputStream() blocks until it
            // reads the peer's stream header; if both sides created the input stream first they would deadlock.
            output = new ObjectOutputStream(clientSocket.getOutputStream());
            output.flush();
            input = new ObjectInputStream(clientSocket.getInputStream());
        } catch (IOException ex) {
            try {
                closeAll();
            } catch (Exception ignored) {
            }
            throw ex;
        }

        readyToStop = false;
        start(); // starts run() on a new thread -> this client is now being served concurrently
    }

    /** Serializes msg and writes it to this client's socket. Safe to call from any thread. */
    public final void sendToClient(Object msg) throws IOException {
        if (clientSocket == null || output == null || readyToStop) {
            throw new SocketException("Socket does not exist or is closed");
        }
        // Several threads may write to the same client at once (its own response + pushes triggered by
        // other clients); the lock keeps their bytes from interleaving on the wire.
        synchronized (output) {
            // reset() clears the stream's "already sent" object cache. Without it, re-sending an object that was
            // sent before transmits only a back-reference, so the receiver would see the OLD state.
            output.reset();
            output.writeObject(msg);
            output.flush();
        }
    }

    public final void close() throws IOException {
        readyToStop = true;
        try {
            closeAll();
        } finally {
            server.clientDisconnected(this);
        }
    }

    public final InetAddress getInetAddress() {
        return clientSocket == null ? null : clientSocket.getInetAddress();
    }

    @Override
    public String toString() {
        return clientSocket == null
                ? "DisconnectedClient"
                : clientSocket.getInetAddress().getHostName() + " (" + clientSocket.getInetAddress().getHostAddress() + ")";
    }

    public void setInfo(String infoType, Object info) {
        if (info == null) {
            savedInfo.remove(infoType);
        } else {
            savedInfo.put(infoType, info);
        }
    }

    public Object getInfo(String infoType) {
        return savedInfo.get(infoType);
    }

    /** Reader loop: one message at a time, until the client disconnects (EOF) or an error occurs. */
    @Override
    public final void run() {
        server.clientConnected(this);
        try {
            while (!readyToStop) {
                Object msg = input.readObject(); // blocks until the client sends the next object
                if (!readyToStop) {
                    server.receiveMessageFromClient(msg, this);
                }
            }
        } catch (EOFException eof) {
            // EOF = the client closed its socket normally -> "clean" disconnect.
            if (!readyToStop) {
                readyToStop = true;
                try {
                    closeAll();
                } catch (IOException ignored) {
                }
                server.clientDisconnected(this);
            }
        } catch (Exception exception) {
            // Anything else (connection reset, killed client, bad class) -> "connection lost".
            if (!readyToStop) {
                readyToStop = true;
                try {
                    closeAll();
                } catch (IOException ignored) {
                }
                server.clientException(this, exception);
            }
        }
    }

    private void closeAll() throws IOException {
        try {
            if (clientSocket != null) {
                clientSocket.close();
            }
        } finally {
            if (output != null) {
                try { output.close(); } catch (IOException ignored) {}
            }
            if (input != null) {
                try { input.close(); } catch (IOException ignored) {}
            }
            output = null;
            input = null;
            clientSocket = null;
        }
    }
}
