package il.ac.braude.parking.common;

/**
 * Domain protocol actions for Smart Campus Parking (Exercise 5).
 */
public enum MessageType {
    SUBSCRIBE_ZONE, // request: payload = zone name (String); response = ArrayList<ParkingSpotDTO>; also joins the zone group
    RESERVE_SPOT,   // request: payload = ReserveSpotRequest; response = updated ParkingSpotDTO or CONFLICT
    RELEASE_SPOT,   // request: payload = ReleaseSpotRequest; response = updated ParkingSpotDTO or NOT_FOUND
    SPOT_UPDATED    // push (server -> clients of that zone): payload = updated ParkingSpotDTO
}
