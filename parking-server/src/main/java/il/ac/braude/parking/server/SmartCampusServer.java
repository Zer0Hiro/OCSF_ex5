package il.ac.braude.parking.server;

import il.ac.braude.ocsfplus.protocol.MessageEnvelope;
import il.ac.braude.ocsfplus.server.EnhancedServer;
import il.ac.braude.parking.common.MessageType;
import il.ac.braude.parking.common.ParkingSpotDTO;
import il.ac.braude.parking.common.ReleaseSpotRequest;
import il.ac.braude.parking.common.ReserveSpotRequest;
import ocsf.server.ConnectionToClient;

import java.util.List;
import java.util.Optional;

/**
 * Smart Campus Parking Server built on top of the standalone braude-ocsf-plus framework.
 * Notice: ZERO socket boilerplate, ZERO switch-case monolith, ZERO manual disconnect maps!
 */
public class SmartCampusServer extends EnhancedServer {

    // LAYER 3 (domain). This class only contains parking logic: sockets, threads, dispatching and
    // client bookkeeping are inherited from EnhancedServer / AbstractServer.

    public static final int DEFAULT_PORT = 5555;

    // Data access goes through the interface, not JDBC directly -> the DB technology can be swapped (Ex7: JPA).
    private final ParkingSpotRepository repository;

    public SmartCampusServer(int port, ParkingSpotRepository repository) {
        super(port);
        this.repository = repository;
        registerHandlers();
    }

    private void registerHandlers() {
        // Working reference example (works out-of-the-box!)
        registerHandler(MessageType.SUBSCRIBE_ZONE, this::handleSubscribeZone);

        // TODO 1 & TODO 2: Complete the handler methods below
        registerHandler(MessageType.RESERVE_SPOT, this::handleReserveSpot);
        registerHandler(MessageType.RELEASE_SPOT, this::handleReleaseSpot);
    }

    /**
     * Reference example:
     * 1. Extracts zone name safely from MessageEnvelope.
     * 2. Adds client to the zone group via braude-ocsf-plus ClientSessionManager.
     * 3. Fetches spots from MySQL and wraps them in a Serializable ArrayList.
     */
    private MessageEnvelope handleSubscribeZone(MessageEnvelope request, ConnectionToClient client) throws Exception {
        String zoneName = request.payloadAs(String.class);
        getSessionManager().joinGroup(zoneName, client);
        List<ParkingSpotDTO> spots = repository.findByZone(zoneName);
        return MessageEnvelope.ok(request, MessageEnvelope.serializableList(spots));
    }

    /**
     * TODO 1 (and TODO 3a): Implement RESERVE_SPOT handler.
     * Steps:
     * 1. Extract ReserveSpotRequest using request.payloadAs(ReserveSpotRequest.class).
     * 2. Call repository.reserveSpot(req.spotId(), req.studentId(), req.expectedVersion()).
     * 3. If Optional is empty -> return MessageEnvelope.conflict(request, "Spot already reserved or version mismatch").
     * 4. If present ->
     *    a) (TODO 3a) Push live SPOT_UPDATED to the spot's zone group:
     *       getSessionManager().sendToGroup(updated.zoneName(), MessageEnvelope.push(MessageType.SPOT_UPDATED, updated));
     *    b) Return MessageEnvelope.ok(request, updated).
     */
    private MessageEnvelope handleReserveSpot(MessageEnvelope request, ConnectionToClient client) throws Exception {
        // TODO 1: payloadAs() checks the payload type; a wrong type throws and EnhancedServer turns it into ERROR.
        ReserveSpotRequest req = request.payloadAs(ReserveSpotRequest.class);
        Optional<ParkingSpotDTO> result = repository.reserveSpot(req.spotId(), req.studentId(), req.expectedVersion());
        if (result.isEmpty()) {
            // Spot already taken, or the client's expectedVersion is stale (someone changed it in between).
            return MessageEnvelope.conflict(request, "Spot already reserved or version mismatch");
        }
        ParkingSpotDTO updated = result.get();
        // TODO 3a: live push to everyone subscribed to this spot's zone (other zones get nothing).
        getSessionManager().sendToGroup(updated.zoneName(), MessageEnvelope.push(MessageType.SPOT_UPDATED, updated));
        return MessageEnvelope.ok(request, updated);
    }

    /**
     * TODO 2 (and TODO 3a): Implement RELEASE_SPOT handler.
     * Steps:
     * 1. Extract ReleaseSpotRequest using request.payloadAs(ReleaseSpotRequest.class).
     * 2. Call repository.releaseSpot(req.spotId(), req.studentId()).
     * 3. If Optional is empty -> return MessageEnvelope.notFound(request, "Spot not reserved by " + req.studentId()).
     * 4. If present ->
     *    a) (TODO 3a) Push live SPOT_UPDATED to the spot's zone group via getSessionManager().sendToGroup(...).
     *    b) Return MessageEnvelope.ok(request, updated).
     */
    private MessageEnvelope handleReleaseSpot(MessageEnvelope request, ConnectionToClient client) throws Exception {
        // TODO 2: only the student who holds the spot can release it (enforced by the repository's WHERE clause).
        ReleaseSpotRequest req = request.payloadAs(ReleaseSpotRequest.class);
        Optional<ParkingSpotDTO> result = repository.releaseSpot(req.spotId(), req.studentId());
        if (result.isEmpty()) {
            return MessageEnvelope.notFound(request, "Spot not reserved by " + req.studentId());
        }
        ParkingSpotDTO updated = result.get();
        // TODO 3a: live push so the zone's subscribers see the spot become AVAILABLE again.
        getSessionManager().sendToGroup(updated.zoneName(), MessageEnvelope.push(MessageType.SPOT_UPDATED, updated));
        return MessageEnvelope.ok(request, updated);
    }

    @Override
    protected void serverStarted() {
        System.out.println("[SERVER] SmartCampusServer is listening on port " + getPort());
    }

    @Override
    protected void serverStopped() {
        System.out.println("[SERVER] SmartCampusServer stopped listening.");
    }

    /** Entry point. Optional arg: port (default 5555). */
    public static void main(String[] args) {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : DEFAULT_PORT;
        ParkingSpotRepository repo = new JdbcParkingSpotRepository();

        // Fail fast: run one real query before opening the port, so DB problems show up immediately.
        try {
            int count = repo.findByZone("ZONE_A").size();
            System.out.println("[DB] Connected to MySQL successfully (ZONE_A spots loaded: " + count + ")");
        } catch (Exception ex) {
            System.err.println("[DB] ERROR: Could not connect to MySQL (" + DatabaseConfig.getUrl() + ")");
            System.err.println("[DB] Check that MySQL is running, sql/schema.sql was executed, and DatabaseConfig password is correct.");
            System.err.println("[DB] Details: " + ex.getMessage());
            return;
        }

        SmartCampusServer server = new SmartCampusServer(port, repo);
        // Shutdown hook: runs on Ctrl+C / IntelliJ Stop, closing the port and all client connections.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                server.close();
            } catch (Exception ignored) {
            }
        }));

        // listen() starts the accept-loop thread and returns; that non-daemon thread keeps the JVM running.
        try {
            server.listen();
        } catch (Exception ex) {
            System.err.println("[SERVER] Failed to start on port " + port + ": " + ex.getMessage());
            System.err.println("[SERVER] Tip: If port is already in use, click Stop (Terminate) on any previous server run!");
        }
    }
}
