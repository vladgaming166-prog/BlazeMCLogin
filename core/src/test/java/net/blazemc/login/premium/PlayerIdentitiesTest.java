package net.blazemc.login.premium;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PlayerIdentitiesTest {

    @Test
    void offlineUuidIsStableAndVersion3() {
        UUID first = PlayerIdentities.offlineUuid("Steve");
        UUID second = PlayerIdentities.offlineUuid("Steve");
        assertThat(first).isEqualTo(second);
        assertThat(first.version()).isEqualTo(3);
        assertThat(PlayerIdentities.matchesOfflineUuid(first, "Steve")).isTrue();
        assertThat(PlayerIdentities.offlineUuid("steve")).isNotEqualTo(first);
    }

    @Test
    void premiumOnlineSessionKeepsMojangUuid() {
        UUID mojang = UUID.fromString("1f48bda5-d011-4abc-a777-6fdbe66647d0");
        UUID offline = PlayerIdentities.offlineUuid("Player");
        UUID forwarded = PlayerIdentities.resolveForwardedUuid(true, mojang, offline, "Player", mojang);
        assertThat(forwarded).isEqualTo(mojang);
    }

    @Test
    void onlineSessionWithOfflineProfileRestoresOriginalMojangUuid() {
        UUID mojang = UUID.fromString("1f48bda5-d011-4abc-a777-6fdbe66647d0");
        UUID offline = PlayerIdentities.offlineUuid("Player");
        UUID forwarded = PlayerIdentities.resolveForwardedUuid(true, offline, mojang, "Player", mojang);
        assertThat(forwarded).isEqualTo(mojang);
    }

    @Test
    void crackedSessionReplacesRandomClientUuidWithStableOfflineUuid() {
        UUID random = UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");
        UUID offline = PlayerIdentities.offlineUuid("CrackedUser");
        UUID forwarded = PlayerIdentities.resolveForwardedUuid(false, random, random, "CrackedUser", null);
        assertThat(forwarded).isEqualTo(offline);
        assertThat(forwarded).isNotEqualTo(random);
    }

    @Test
    void crackedSessionKeepsExistingOfflineUuid() {
        UUID offline = PlayerIdentities.offlineUuid("CrackedUser");
        UUID forwarded = PlayerIdentities.resolveForwardedUuid(false, offline, offline, "CrackedUser", null);
        assertThat(forwarded).isEqualTo(offline);
    }

    @Test
    void detectorRestoredMojangUuidIsNotReplacedWhenHandshakeIsOffline() {
        UUID mojang = UUID.fromString("1f48bda5-d011-4abc-a777-6fdbe66647d0");
        UUID forwarded = PlayerIdentities.resolveForwardedUuid(false, mojang, mojang, "Player", mojang);
        assertThat(forwarded).isEqualTo(mojang);
    }

    @Test
    void neverInventAUuidWhenOnlineProfileIsMissing() {
        UUID offline = PlayerIdentities.offlineUuid("Player");
        UUID forwarded = PlayerIdentities.resolveForwardedUuid(true, offline, offline, "Player", null);
        assertThat(forwarded).isEqualTo(offline);
    }

    @Test
    void parseMojangHexAcceptsCompactAndDashed() {
        UUID expected = UUID.fromString("1f48bda5-d011-4abc-a777-6fdbe66647d0");
        assertThat(PlayerIdentities.parseMojangHex("1f48bda5d0114abca7776fdbe66647d0")).isEqualTo(expected);
        assertThat(PlayerIdentities.parseMojangHex("1f48bda5-d011-4abc-a777-6fdbe66647d0")).isEqualTo(expected);
        assertThat(PlayerIdentities.parseMojangHex("nope")).isNull();
    }

    @Test
    void forceOnlineModeOnlyForPremiumNamesThatAreNotDeclaredOffline() {
        UUID mojang = UUID.fromString("1f48bda5-d011-4abc-a777-6fdbe66647d0");
        UUID offline = PlayerIdentities.offlineUuid("Player");
        assertThat(PlayerIdentities.shouldForceOnlineMode(mojang, "Player", mojang)).isTrue();
        assertThat(PlayerIdentities.shouldForceOnlineMode(null, "Player", mojang)).isTrue();
        assertThat(PlayerIdentities.shouldForceOnlineMode(offline, "Player", mojang)).isFalse();
        assertThat(PlayerIdentities.shouldForceOnlineMode(mojang, "Player", null)).isFalse();
    }

    @Test
    void extractUuidFromMojangJson() {
        UUID uuid = MojangProfileClient.extractUuid("{\"id\":\"1f48bda5d0114abca7776fdbe66647d0\",\"name\":\"Player\"}");
        assertThat(uuid).isEqualTo(UUID.fromString("1f48bda5-d011-4abc-a777-6fdbe66647d0"));
    }
}
