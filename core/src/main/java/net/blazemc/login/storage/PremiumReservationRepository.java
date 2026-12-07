package net.blazemc.login.storage;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

public final class PremiumReservationRepository {

    private final DatabaseManager database;

    public PremiumReservationRepository(DatabaseManager database) {
        this.database = database;
    }

    public Optional<PremiumReservationRecord> findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        String lower = username.toLowerCase(Locale.ROOT);
        try (Connection connection = database.connection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username_lower, premium_uuid, reserved_at, status FROM premium_username_reservations WHERE username_lower = ?")) {
            statement.setString(1, lower);
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(read(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("premium reservation lookup failed", ex);
        }
    }

    public Optional<PremiumReservationRecord> findByUuid(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        try (Connection connection = database.connection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username_lower, premium_uuid, reserved_at, status FROM premium_username_reservations WHERE premium_uuid = ?")) {
            statement.setString(1, uuid.toString());
            try (ResultSet rs = statement.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(read(rs));
                }
                return Optional.empty();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("premium reservation uuid lookup failed", ex);
        }
    }

    /**
     * Inserts a reservation for a verified premium UUID. Existing rows for the
     * same username+uuid are left untouched. A different uuid for the same
     * username is not overwritten.
     */
    public Optional<PremiumReservationRecord> reserveVerified(String username, UUID premiumUuid, long now) {
        if (username == null || username.isBlank() || premiumUuid == null) {
            return Optional.empty();
        }
        String lower = username.toLowerCase(Locale.ROOT);
        Optional<PremiumReservationRecord> existing = findByUsername(lower);
        if (existing.isPresent()) {
            return existing;
        }
        try (Connection connection = database.connection();
             PreparedStatement statement = connection.prepareStatement(
                     "INSERT INTO premium_username_reservations(username_lower, premium_uuid, reserved_at, status) VALUES(?,?,?,?)")) {
            statement.setString(1, lower);
            statement.setString(2, premiumUuid.toString());
            statement.setLong(3, now);
            statement.setString(4, "ACTIVE");
            statement.executeUpdate();
            return Optional.of(new PremiumReservationRecord(lower, premiumUuid, now, "ACTIVE"));
        } catch (SQLException ex) {
            Optional<PremiumReservationRecord> raced = findByUsername(lower);
            if (raced.isPresent()) {
                return raced;
            }
            throw new IllegalStateException("premium reservation insert failed", ex);
        }
    }

    public List<PremiumReservationRecord> listAll() {
        try (Connection connection = database.connection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT username_lower, premium_uuid, reserved_at, status FROM premium_username_reservations ORDER BY username_lower");
             ResultSet rs = statement.executeQuery()) {
            List<PremiumReservationRecord> out = new ArrayList<>();
            while (rs.next()) {
                out.add(read(rs));
            }
            return out;
        } catch (SQLException ex) {
            throw new IllegalStateException("premium reservation list failed", ex);
        }
    }

    private static PremiumReservationRecord read(ResultSet rs) throws SQLException {
        return new PremiumReservationRecord(
                rs.getString("username_lower"),
                UUID.fromString(rs.getString("premium_uuid")),
                rs.getLong("reserved_at"),
                rs.getString("status")
        );
    }
}
