package ocsf.server;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Core OCSF AbstractServer class (Java 25 ready).
 * GOLDEN RULE: Do NOT modify this class! Extend il.ac.braude.ocsfplus.server.EnhancedServer instead.
 */
public abstract class AbstractServer implements Runnable {

    // LAYER 1 (raw OCSF). Threading model of the server side:
    //   * ONE "listener" thread (this.run()) loops on serverSocket.accept() waiting for new clients.
    //   * For EVERY accepted client a NEW ConnectionToClient thread is started, which loops reading
    //     that client's messages. So N clients = N reader threads + 1 listener thread.
    //   * Because messages from different clients arrive on different threads, handleMessageFromClient()
    //     can run concurrently -> shared state (e.g. the DB) must be thread-safe (see TODO 4).

    // The OS-level listening socket bound to `port`. accept() on it returns one Socket per new client.
    private ServerSocket serverSocket = null;
    // The thread running run() (the accept loop). null when not listening.
    private Thread connectionListener = null;
    private int port;
    // SO_TIMEOUT for accept(): accept() gives up after 500 ms with an InterruptedIOException, so the
    // loop in run() wakes up regularly to re-check readyToStop (otherwise stopListening() could hang forever).
    private int timeout = 500;
    // BACKLOG = max length of the OS queue of "pending" connections: clients whose TCP handshake has
    // completed but that our code has NOT yet picked up with accept(). If 50 clients connect faster than
    // the accept loop drains them, connection #51 is refused / times out on the client side.
    // It is NOT a limit on the total number of connected clients (accepted clients leave the queue).
    private int backlog = 50;
    // All ConnectionToClient threads are created in this group, so the server can enumerate / count /
    // close every connected client (getClientConnections(), getNumberOfClients(), close()).
    private final ThreadGroup clientThreadGroup;
    // Stop flag shared between threads. `volatile` guarantees a write by one thread (stopListening())
    // is immediately visible to the listener thread reading it in the loop.
    private volatile boolean readyToStop = true;

    public AbstractServer(int port) {
        this.port = port;
        this.clientThreadGroup = new ThreadGroup("ConnectionToClient threads");
    }

    /** Opens the server socket (if needed) and starts the background accept-loop thread. Returns immediately. */
    public final void listen() throws IOException {
        if (!isListening()) {
            if (serverSocket == null) {
                serverSocket = new ServerSocket(getPort(), backlog);
            }
            serverSocket.setSoTimeout(timeout);
            readyToStop = false;
            connectionListener = new Thread(this, "OCSF-ServerListener-" + port);
            connectionListener.start();
        }
    }

    /** Stops accepting NEW clients; already-connected clients stay connected. */
    public final void stopListening() {
        readyToStop = true;
    }

    /** Full shutdown: stop accepting, close the server socket, and disconnect every connected client. */
    public final void close() throws IOException {
        if (serverSocket == null) {
            return;
        }
        stopListening();
        try {
            serverSocket.close();
        } finally {
            Thread[] clientThreads = getClientConnections();
            for (Thread t : clientThreads) {
                if (t instanceof ConnectionToClient) {
                    try {
                        ((ConnectionToClient) t).close();
                    } catch (Exception ignored) {
                    }
                }
            }
            serverSocket = null;
            serverClosed();
        }
    }

    /** Raw broadcast to every connected client; failures for individual clients are silently ignored. */
    public void sendToAllClients(Object msg) {
        Thread[] clientThreads = getClientConnections();
        for (Thread t : clientThreads) {
            if (t instanceof ConnectionToClient) {
                try {
                    ((ConnectionToClient) t).sendToClient(msg);
                } catch (Exception ignored) {
                }
            }
        }
    }

    public final boolean isListening() {
        return connectionListener != null && connectionListener.isAlive() && !readyToStop;
    }

    /** Snapshot of the currently alive ConnectionToClient threads. */
    public final synchronized Thread[] getClientConnections() {
        Thread[] clientThreads = new Thread[clientThreadGroup.activeCount()];
        clientThreadGroup.enumerate(clientThreads);
        return clientThreads;
    }

    public final int getNumberOfClients() {
        return clientThreadGroup.activeCount();
    }

    public final int getPort() {
        return port;
    }

    public final void setPort(int port) {
        this.port = port;
    }

    public final void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    public final void setBacklog(int backlog) {
        this.backlog = backlog;
    }

    /** The accept loop, executed on the listener thread started by listen(). */
    @Override
    public final void run() {
        serverStarted();
        try {
            while (!readyToStop) {
                try {
                    // Blocks until a client connects (or the 500 ms timeout expires).
                    // Takes the next connection out of the OS backlog queue.
                    Socket clientSocket = serverSocket.accept();
                    // Creating the ConnectionToClient also STARTS its reader thread (see its constructor).
                    synchronized (this) {
                        if (!readyToStop) {
                            new ConnectionToClient(this.clientThreadGroup, clientSocket, this);
                        } else {
                            clientSocket.close();
                        }
                    }
                } catch (InterruptedIOException ignored) {
                    // Allows periodic readyToStop check
                }
            }
        } catch (IOException exception) {
            if (!readyToStop) {
                listeningException(exception);
            }
        } finally {
            readyToStop = true;
            connectionListener = null;
            serverStopped();
        }
    }

    // ---- Hook methods (Template Method pattern): empty defaults, subclasses override what they need.
    // EnhancedServer overrides them; your domain server should NOT override AbstractServer hooks directly.

    protected void clientConnected(ConnectionToClient client) {
    }

    protected synchronized void clientDisconnected(ConnectionToClient client) {
    }

    protected synchronized void clientException(ConnectionToClient client, Throwable exception) {
    }

    protected void listeningException(Throwable exception) {
    }

    protected void serverStarted() {
    }

    protected void serverStopped() {
    }

    protected void serverClosed() {
    }

    // Called on the CLIENT'S reader thread for every object it receives. EnhancedServer implements it as a dispatcher.
    protected abstract void handleMessageFromClient(Object msg, ConnectionToClient client);

    /**
     * Intentionally NOT synchronized so multiple clients can be served concurrently.
     */
    final void receiveMessageFromClient(Object msg, ConnectionToClient client) {
        this.handleMessageFromClient(msg, client);
    }
}
