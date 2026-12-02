package il.ac.braude.parking.client;

import il.ac.braude.ocsfplus.protocol.MessageEnvelope;
import il.ac.braude.ocsfplus.server.EnhancedServer;
import il.ac.braude.parking.common.MessageType;
import il.ac.braude.parking.common.ParkingSpotDTO;
import il.ac.braude.parking.common.ReserveSpotRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Isolated test for parking-client (uses an in-memory stub server — NO MySQL required!).
 * Verifies TODO 3b (onSpotUpdated live push) and TODO 3c (clean client disconnect).
 */
class ParkingClientServiceTest {

    @Test
    void pushListenerAndCleanDisconnectWork() throws Exception {
        int port = 5568;
        ParkingSpotDTO sample = new ParkingSpotDTO("A-01", "ZONE_A", "AVAILABLE", null, 1);

        EnhancedServer stubServer = new EnhancedServer(port) {
            {
                registerHandler(MessageType.SUBSCRIBE_ZONE, (req, client) -> {
                    getSessionManager().joinGroup(req.payloadAs(String.class), client);
                    return MessageEnvelope.ok(req, MessageEnvelope.serializableList(List.of(sample)));
                });
                registerHandler(MessageType.RESERVE_SPOT, (req, client) -> {
                    ReserveSpotRequest r = req.payloadAs(ReserveSpotRequest.class);
                    ParkingSpotDTO updated = new ParkingSpotDTO(r.spotId(), "ZONE_A", "RESERVED", r.studentId(), 2);
                    getSessionManager().sendToGroup("ZONE_A", MessageEnvelope.push(MessageType.SPOT_UPDATED, updated));
                    return MessageEnvelope.ok(req, updated);
                });
            }
        };

        ParkingClientService service = new ParkingClientService("localhost", port);
        CompletableFuture<ParkingSpotDTO> pushReceived = new CompletableFuture<>();
        service.onSpotUpdated(pushReceived::complete);

        try {
            stubServer.listen();
            Thread.sleep(100);
            service.connect();

            List<ParkingSpotDTO> spots = service.subscribeZone("ZONE_A");
            assertEquals(1, spots.size());

            service.reserveSpot("A-01", "S-3001", 1);
            ParkingSpotDTO pushed = pushReceived.get(3, TimeUnit.SECONDS);
            assertEquals("A-01", pushed.spotId());
            assertEquals("RESERVED", pushed.status());

            service.disconnect();
            assertFalse(service.isConnected(), "TODO 3c: disconnect() must close the client connection cleanly");
        } finally {
            service.disconnect();
            stubServer.close();
        }
    }
}
