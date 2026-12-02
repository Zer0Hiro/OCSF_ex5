package il.ac.braude.ocsfplus.client;

import il.ac.braude.ocsfplus.protocol.MessageEnvelope;
import ocsf.client.AbstractClient;

import java.io.IOException;
import java.io.Serializable;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Upgraded OCSF Client built ON TOP OF AbstractClient (Open-Closed Principle).
 * Features:
 * - Asynchronous request-response matching via correlationId + CompletableFuture (ready for JavaFX in Ex6!).
 * - Push notification listeners (onPush) for real-time updates from server groups.
 * - Clean client-side disconnect handling that fails pending futures immediately.
 */
public class EnhancedClient extends AbstractClient {

    // Requests sent but not yet answered: correlationId -> future that the caller is waiting on.
    // When a response with the same correlationId arrives, that future is completed.
    private final Map<String, CompletableFuture<MessageEnvelope>> pendingRequests = new ConcurrentHashMap<>();
    // Push action name (e.g. "SPOT_UPDATED") -> listeners to call when such a push arrives.
    // CopyOnWriteArrayList: safe to iterate on the reader thread while another thread adds a listener.
    private final Map<String, List<Consumer<MessageEnvelope>>> pushListeners = new ConcurrentHashMap<>();
    private volatile Consumer<String> onDisconnectedCallback;

    public EnhancedClient(String host, int port) {
        super(host, port);
    }

    public void connect() throws IOException {
        openConnection();
    }

    public void disconnect() {
        failAllPending("Client disconnected cleanly");
        if (isConnected()) {
            try {
                closeConnection();
            } catch (IOException ex) {
                System.err.println("[CLIENT] Error while closing connection: " + ex.getMessage());
            }
        }
    }

    /** Registers a callback for server-initiated messages (pushes) with the given action. */
    public void onPush(Enum<?> action, Consumer<MessageEnvelope> listener) {
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(listener, "listener must not be null");
        pushListeners.computeIfAbsent(action.name(), k -> new CopyOnWriteArrayList<>()).add(listener);
    }

    public void setOnDisconnected(Consumer<String> callback) {
        this.onDisconnectedCallback = callback;
    }

    /**
     * Asynchronous request: sends and returns immediately with a future that completes when the matching
     * response arrives on the reader thread. Never blocks the caller (important for a JavaFX UI thread).
     */
    public CompletableFuture<MessageEnvelope> sendRequest(Enum<?> action, Serializable payload) {
        MessageEnvelope request = MessageEnvelope.request(action, payload); // gets a fresh random correlationId
        CompletableFuture<MessageEnvelope> future = new CompletableFuture<>();
        // Register BEFORE sending, so a very fast response can never arrive before we are waiting for it.
        pendingRequests.put(request.getCorrelationId(), future);

        try {
            sendToServer(request);
        } catch (IOException ex) {
            pendingRequests.remove(request.getCorrelationId());
            future.completeExceptionally(ex);
        }
        return future;
    }

    /** Blocking version: waits up to timeoutSeconds for the response (throws TimeoutException otherwise). */
    public MessageEnvelope sendRequestSync(Enum<?> action, Serializable payload, long timeoutSeconds) throws Exception {
        CompletableFuture<MessageEnvelope> future = sendRequest(action, payload);
        try {
            return future.get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (Exception ex) {
            future.cancel(true);
            throw ex;
        }
    }

    /** Runs on the reader thread. Routes each message: response -> its waiting future, push -> listeners. */
    @Override
    protected void handleMessageFromServer(Object msg) {
        if (!(msg instanceof MessageEnvelope envelope)) {
            System.err.println("[CLIENT] Ignored unexpected message type: " + msg);
            return;
        }

        // Has a correlationId -> it is the answer to one of OUR requests.
        if (!envelope.isPush()) {
            CompletableFuture<MessageEnvelope> future = pendingRequests.remove(envelope.getCorrelationId());
            if (future != null) {
                future.complete(envelope);
            }
            return;
        }

        // No correlationId -> server-initiated push (e.g. another client reserved a spot in our zone).
        List<Consumer<MessageEnvelope>> listeners = pushListeners.get(envelope.getAction());
        if (listeners != null) {
            for (Consumer<MessageEnvelope> listener : listeners) {
                listener.accept(envelope);
            }
        }
    }

    @Override
    protected void connectionClosed() {
        failAllPending("Connection closed by server or client");
        if (onDisconnectedCallback != null) {
            onDisconnectedCallback.accept("Connection closed");
        }
    }

    @Override
    protected void connectionException(Exception exception) {
        failAllPending("Connection lost: " + exception.getMessage());
        if (onDisconnectedCallback != null) {
            onDisconnectedCallback.accept("Connection lost: " + exception.getMessage());
        }
    }

    /** Completes every waiting future with an error, so no caller hangs forever after a disconnect. */
    protected void failAllPending(String reason) {
        IOException error = new IOException(reason);
        for (Map.Entry<String, CompletableFuture<MessageEnvelope>> entry : pendingRequests.entrySet()) {
            CompletableFuture<MessageEnvelope> future = pendingRequests.remove(entry.getKey());
            if (future != null && !future.isDone()) {
                future.completeExceptionally(error);
            }
        }
    }
}
