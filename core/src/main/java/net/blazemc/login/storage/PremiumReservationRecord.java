package net.blazemc.login.storage;

import java.util.UUID;

public record PremiumReservationRecord(
        String usernameLower,
        UUID premiumUuid,
        long reservedAt,
        String status
) {
}
