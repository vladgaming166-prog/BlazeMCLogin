package net.blazemc.login.lobby;

/**
 * Resolved teleport target. {@code present=false} means the plugin should not teleport.
 */
public record AuthDestination(
        boolean present,
        String world,
        String worldUid,
        boolean hasCoordinates,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        String kind
) {
    public static AuthDestination none() {
        return new AuthDestination(false, "", "", false, 0, 80, 0, 0, 0, "none");
    }

    public static AuthDestination position(String world, double x, double y, double z, float yaw, float pitch, String kind) {
        return position(world, "", x, y, z, yaw, pitch, kind);
    }

    public static AuthDestination position(String world, String worldUid, double x, double y, double z, float yaw, float pitch, String kind) {
        if ((world == null || world.isBlank()) && (worldUid == null || worldUid.isBlank())) {
            return none();
        }
        return new AuthDestination(true, world == null ? "" : world, worldUid == null ? "" : worldUid, true, x, y, z, yaw, pitch, kind);
    }

    public static AuthDestination worldOnly(String world, String kind) {
        return worldOnly(world, "", kind);
    }

    public static AuthDestination worldOnly(String world, String worldUid, String kind) {
        if ((world == null || world.isBlank()) && (worldUid == null || worldUid.isBlank())) {
            return none();
        }
        return new AuthDestination(true, world == null ? "" : world, worldUid == null ? "" : worldUid, false, 0, 80, 0, 0, 0, kind);
    }
}
