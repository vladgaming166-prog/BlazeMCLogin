package net.blazemc.login.premium;

import java.util.UUID;

public interface MinecraftProfileLookup {

    LookupResult lookup(String username);

    enum ProfileStatus {
        PREMIUM,
        CRACKED,
        UNAVAILABLE
    }

    record LookupResult(ProfileStatus status, UUID premiumUuid) {
        public static LookupResult premium(UUID uuid) {
            return new LookupResult(ProfileStatus.PREMIUM, uuid);
        }

        public static LookupResult cracked() {
            return new LookupResult(ProfileStatus.CRACKED, null);
        }

        public static LookupResult unavailable() {
            return new LookupResult(ProfileStatus.UNAVAILABLE, null);
        }

        public boolean premium() {
            return status == ProfileStatus.PREMIUM;
        }
    }
}
