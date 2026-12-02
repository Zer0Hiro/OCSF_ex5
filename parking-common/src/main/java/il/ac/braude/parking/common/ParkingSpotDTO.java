package il.ac.braude.parking.common;

import java.io.Serializable;

/**
 * Pure Serializable DTO representing a parking spot transferred over braude-ocsf-plus.
 */
// `record` = immutable data class: Java generates the constructor, accessors (spotId(), ...), equals/hashCode/toString.
// Lives in parking-common because BOTH client and server must have the exact same class to (de)serialize it.
public record ParkingSpotDTO(
        String spotId,     // e.g. "A-01"
        String zoneName,   // e.g. "ZONE_A" (also used as the push group name)
        String status,     // "AVAILABLE" or "RESERVED"
        String reservedBy, // student id, or null when available
        int version        // Optimistic Locking counter: incremented on every change of the row
) implements Serializable {
    private static final long serialVersionUID = 1L;
}
