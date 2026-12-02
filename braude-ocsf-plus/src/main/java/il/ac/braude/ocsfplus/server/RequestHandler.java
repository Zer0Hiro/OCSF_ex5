package il.ac.braude.ocsfplus.server;

import il.ac.braude.ocsfplus.protocol.MessageEnvelope;
import ocsf.server.ConnectionToClient;

/**
 * Functional interface for the Command Dispatcher pattern inside EnhancedServer.
 */
@FunctionalInterface
public interface RequestHandler {
    /**
     * @param request the incoming envelope (action + correlationId + payload)
     * @param client  the connection that sent it (e.g. to add it to a group)
     * @return the response sent back to that client, or null to send nothing.
     *         Thrown exceptions are turned into an ERROR response by EnhancedServer.
     */
    MessageEnvelope handle(MessageEnvelope request, ConnectionToClient client) throws Exception;
}
