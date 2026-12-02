package il.ac.braude.parking.common;

import java.io.Serializable;

/**
 * Request DTO for reserving a parking spot with Optimistic Locking version check.
 */
public record ReserveSpotRequest(
        String spotId,
        String studentId,
        // The version the client last saw. The reservation succeeds only if the DB row still has this version,
        // i.e. nobody changed the spot since the client looked at it.
        int expectedVersion
) implements Serializable {
    private static final long serialVersionUID = 1L;
}
