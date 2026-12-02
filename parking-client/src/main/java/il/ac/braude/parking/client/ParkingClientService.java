package il.ac.braude.parking.client;

import il.ac.braude.ocsfplus.client.EnhancedClient;
import il.ac.braude.ocsfplus.protocol.MessageEnvelope;
import il.ac.braude.parking.common.MessageType;
import il.ac.braude.parking.common.ParkingSpotDTO;
import il.ac.braude.parking.common.ReleaseSpotRequest;
import il.ac.braude.parking.common.ReserveSpotRequest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Domain Client Gateway built on top of the standalone braude-ocsf-plus framework.
 * Notice:
 * - This module has ZERO dependency on MySQL or parking-server!
 * - In Exercise 6, JavaFX controllers will call these EXACT methods (and wrap UI updates in Platform.runLater).
 */
public class ParkingClientService {

    // Composition, not inheritance: this service HAS an EnhancedClient and exposes only parking operations,
    // so UI code never sees envelopes' correlation ids, sockets or threads.
    private final EnhancedClient client;

    public ParkingClientService(String host, int port) {
        this.client = new EnhancedClient(host, port);
    }

    public void connect() throws IOException {
        client.connect();
    }

    public boolean isConnected() {
        return client.isConnected();
    }

    /** Reference example: subscribes to a parking zone and returns its current spots. */
    @SuppressWarnings("unchecked")
    public List<ParkingSpotDTO> subscribeZone(String zoneName) throws Exception {
        MessageEnvelope resp = client.sendRequestSync(MessageType.SUBSCRIBE_ZONE, zoneName, 5);
        if (!resp.isOk()) {
            throw new IllegalStateException("Subscribe failed: " + resp.getErrorMessage());
        }
        // Server sends an ArrayList<ParkingSpotDTO>; generics are erased at runtime, hence the unchecked cast.
        return resp.payloadAs(ArrayList.class);
    }

    /** Asynchronous reserve call (ready for JavaFX in Exercise 6!). */
    public CompletableFuture<MessageEnvelope> reserveSpotAsync(String spotId, String studentId, int expectedVersion) {
        ReserveSpotRequest req = new ReserveSpotRequest(spotId, studentId, expectedVersion);
        return client.sendRequest(MessageType.RESERVE_SPOT, req);
    }

    public MessageEnvelope reserveSpot(String spotId, String studentId, int expectedVersion) throws Exception {
        ReserveSpotRequest req = new ReserveSpotRequest(spotId, studentId, expectedVersion);
        return client.sendRequestSync(MessageType.RESERVE_SPOT, req, 5);
    }

    public MessageEnvelope releaseSpot(String spotId, String studentId) throws Exception {
        ReleaseSpotRequest req = new ReleaseSpotRequest(spotId, studentId);
        return client.sendRequestSync(MessageType.RELEASE_SPOT, req, 5);
    }

    /**
     * TODO 3b: Wire real-time SPOT_UPDATED push notifications from EnhancedClient to the caller's listener.
     * Hint: Call client.onPush(MessageType.SPOT_UPDATED, envelope -> listener.accept(envelope.payloadAs(ParkingSpotDTO.class)));
     */
    public void onSpotUpdated(Consumer<ParkingSpotDTO> listener) {
        // TODO 3b: unwrap the envelope so callers only ever see the domain DTO.
        // Note: the listener runs on the client's reader thread (JavaFX in Ex6 must use Platform.runLater).
        client.onPush(MessageType.SPOT_UPDATED, envelope -> listener.accept(envelope.payloadAs(ParkingSpotDTO.class)));
    }

    public void onDisconnected(Consumer<String> callback) {
        client.setOnDisconnected(callback);
    }

    /**
     * TODO 3c: Perform a clean client-side disconnect using the braude-ocsf-plus framework.
     * Hint: Call client.disconnect();
     */
    public void disconnect() {
        // TODO 3c: fails pending requests immediately and closes the socket; the server sees EOF and
        // removes this client from all groups.
        client.disconnect();
    }
}
