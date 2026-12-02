package il.ac.braude.ocsfplus.server;

import il.ac.braude.ocsfplus.protocol.MessageEnvelope;
import ocsf.server.AbstractServer;
import ocsf.server.ConnectionToClient;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Upgraded OCSF Server built ON TOP OF AbstractServer (Open-Closed Principle).
 * Features:
 * - Command Dispatcher (Map<action, RequestHandler>) instead of giant switch-case blocks.
 * - ClientSessionManager for Unicast, Group (Multicast), Broadcast, and automatic disconnect cleanup.
 * - Clean lifecycle hooks (onClientConnected / onClientDisconnected) for domain subclasses.
 * - Exception boundary so one malformed request never crashes the server.
 */
public abstract class EnhancedServer extends AbstractServer {

    // LAYER 2. Request flow for every message:
    //   ConnectionToClient reader thread -> handleMessageFromClient() -> look up handler by envelope action
    //   -> handler returns a response envelope -> sent back ONLY to the requesting client (unicast).
    // Pushes to other clients (e.g. SPOT_UPDATED) are sent explicitly by handlers via getSessionManager().

    // Command Dispatcher: action name (enum.name(), e.g. "RESERVE_SPOT") -> code that handles it.
    // ConcurrentHashMap because handlers are read from many client threads at once.
    private final Map<String, RequestHandler> handlers = new ConcurrentHashMap<>();
    // Tracks connected clients + their groups (zones) for unicast / multicast / broadcast.
    private final ClientSessionManager sessionManager = new ClientSessionManager();

    public EnhancedServer(int port) {
        super(port);
    }

    public ClientSessionManager getSessionManager() {
        return sessionManager;
    }

    /** Binds an action to its handler. Usually called from the subclass constructor. */
    protected final void registerHandler(Enum<?> action, RequestHandler handler) {
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(handler, "handler must not be null");
        handlers.put(action.name(), handler);
    }

    /** Optional hook for domain subclasses after a client is registered. */
    protected void onClientConnected(String clientId, ConnectionToClient client) {
    }

    /** Optional hook for domain subclasses after a client is disconnected & cleaned up. */
    protected void onClientDisconnected(String clientId, ConnectionToClient client, String reason) {
    }

    // The three overrides below are `final`: the framework owns session bookkeeping (register on connect,
    // remove from all groups on disconnect/crash). Subclasses get the simpler onClient* hooks instead.
    @Override
    protected final void clientConnected(ConnectionToClient client) {
        String clientId = sessionManager.registerClient(client);
        System.out.println("[SERVER] Client connected: " + clientId + " from " + client
                + " (total connected: " + sessionManager.getConnectedCount() + ")");
        onClientConnected(clientId, client);
    }

    @Override
    protected final synchronized void clientDisconnected(ConnectionToClient client) {
        String clientId = sessionManager.getClientId(client);
        sessionManager.unregisterClient(client);
        System.out.println("[SERVER] Client disconnected cleanly: " + clientId
                + " (total connected: " + sessionManager.getConnectedCount() + ")");
        onClientDisconnected(clientId, client, "clean disconnect");
    }

    @Override
    protected final synchronized void clientException(ConnectionToClient client, Throwable exception) {
        String clientId = sessionManager.getClientId(client);
        sessionManager.unregisterClient(client);
        String reason = exception != null ? exception.getMessage() : "connection lost";
        System.out.println("[SERVER] Client connection lost (" + clientId + "): " + reason
                + " (total connected: " + sessionManager.getConnectedCount() + ")");
        onClientDisconnected(clientId, client, reason);
    }

    /** Dispatcher. Runs on the sending client's own thread, so different clients are handled in parallel. */
    @Override
    protected final void handleMessageFromClient(Object msg, ConnectionToClient client) {
        // 1. Protocol check: only MessageEnvelope objects are accepted.
        if (!(msg instanceof MessageEnvelope request)) {
            sessionManager.sendToClient(client,
                    MessageEnvelope.error(null, "Unsupported payload: expected MessageEnvelope"));
            return;
        }

        // 2. Find the handler registered for this action.
        RequestHandler handler = handlers.get(request.getAction());
        if (handler == null) {
            sessionManager.sendToClient(client,
                    MessageEnvelope.error(request, "No handler registered for action: " + request.getAction()));
            return;
        }

        // 3. Run it inside an exception boundary: a bug or DB error becomes an ERROR response to that client
        //    instead of killing its connection thread.
        try {
            MessageEnvelope response = handler.handle(request, client);
            if (response != null) {
                sessionManager.sendToClient(client, response);
            }
        } catch (Exception ex) {
            System.err.println("[SERVER] Error handling action " + request.getAction() + ": " + ex.getMessage());
            sessionManager.sendToClient(client,
                    MessageEnvelope.error(request, "Server error: " + ex.getMessage()));
        }
    }
}
