package il.ac.braude.parking.server;

import il.ac.braude.parking.common.ParkingSpotDTO;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC implementation of ParkingSpotRepository over MySQL.
 */
public class JdbcParkingSpotRepository implements ParkingSpotRepository {

    // A NEW JDBC connection per call (no pool). Simple and thread-safe, because every client thread gets its
    // own Connection; acceptable for this exercise, but a real system would use a pool such as HikariCP.
    // All SQL below uses PreparedStatement with `?` parameters -> values are never concatenated into SQL,
    // which prevents SQL injection.
    private Connection getConnection() throws SQLException {
        return DriverManager.getConnection(
                DatabaseConfig.getUrl(),
                DatabaseConfig.getUser(),
                DatabaseConfig.getPassword()
        );
    }

    @Override
    public List<ParkingSpotDTO> findByZone(String zoneName) throws SQLException {
        String sql = "SELECT spot_id, zone_name, status, reserved_by, version "
                + "FROM parking_spots WHERE zone_name = ? ORDER BY spot_id";
        List<ParkingSpotDTO> spots = new ArrayList<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, zoneName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    spots.add(mapRow(rs));
                }
            }
        }
        return spots;
    }

    @Override
    public Optional<ParkingSpotDTO> findById(String spotId) throws SQLException {
        String sql = "SELECT spot_id, zone_name, status, reserved_by, version "
                + "FROM parking_spots WHERE spot_id = ?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, spotId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
            }
        }
        return Optional.empty();
    }

    /**
     * TODO 4: Fix the Race Condition using Optimistic Locking!
     *
     * Currently, this method uses a vulnerable "Check-Then-Act" pattern:
     *   1. SELECT status (multiple threads all read 'AVAILABLE' at the same time)
     *   2. UPDATE without checking status or version (everyone overwrites everyone!)
     *
     * Replace the body below with a SINGLE atomic UPDATE statement:
     *   UPDATE parking_spots
     *   SET status = 'RESERVED', reserved_by = ?, version = version + 1
     *   WHERE spot_id = ? AND status = 'AVAILABLE' AND version = ?
     *
     * If ps.executeUpdate() == 1 -> return findById(spotId);
     * Otherwise -> return Optional.empty();
     */
    @Override
    public Optional<ParkingSpotDTO> reserveSpot(String spotId, String studentId, int expectedVersion) throws SQLException {
        // TODO 4: Optimistic Locking. Check and change happen in ONE statement, so there is no gap between
        // "read AVAILABLE" and "write RESERVED" for another thread to slip into.
        // InnoDB locks the spot_id row during the UPDATE: when 10 threads race, the first one changes the row
        // (version 1 -> 2); the other 9 then find version = 2 / status = RESERVED, match 0 rows and get CONFLICT.
        String optimisticSql = "UPDATE parking_spots "
                + "SET status = 'RESERVED', reserved_by = ?, version = version + 1 "
                + "WHERE spot_id = ? AND status = 'AVAILABLE' AND version = ?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(optimisticSql)) {
            ps.setString(1, studentId);
            ps.setString(2, spotId);
            ps.setInt(3, expectedVersion);
            int updated = ps.executeUpdate(); // number of rows changed: 1 = we won, 0 = taken or stale version
            if (updated == 1) {
                return findById(spotId);
            }
        }
        return Optional.empty();
    }

    // Already atomic: the WHERE clause checks the preconditions (spot is RESERVED by this student) inside the
    // single UPDATE, so the DB does check + change in one step. executeUpdate() returns the number of rows changed:
    // 1 = success, 0 = spot not reserved / reserved by someone else.
    @Override
    public Optional<ParkingSpotDTO> releaseSpot(String spotId, String studentId) throws SQLException {
        String sql = "UPDATE parking_spots "
                + "SET status = 'AVAILABLE', reserved_by = NULL, version = version + 1 "
                + "WHERE spot_id = ? AND status = 'RESERVED' AND reserved_by = ?";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, spotId);
            ps.setString(2, studentId);
            int updated = ps.executeUpdate();
            if (updated == 1) {
                return findById(spotId);
            }
        }
        return Optional.empty();
    }

    @Override
    public void resetAllSpotsForTesting() throws SQLException {
        String sql = "UPDATE parking_spots SET status = 'AVAILABLE', reserved_by = NULL, version = 1";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.executeUpdate();
        }
    }

    /** Converts the current ResultSet row into an immutable DTO that can be sent over the network. */
    private ParkingSpotDTO mapRow(ResultSet rs) throws SQLException {
        return new ParkingSpotDTO(
                rs.getString("spot_id"),
                rs.getString("zone_name"),
                rs.getString("status"),
                rs.getString("reserved_by"),
                rs.getInt("version")
        );
    }
}
