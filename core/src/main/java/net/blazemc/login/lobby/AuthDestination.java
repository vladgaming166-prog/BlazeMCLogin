package net.blazemc.login.lobby;

/**
 * Resolved teleport target. {@code present=false} means the plugin should not teleport.
 */
public record AuthDestination(
        boolean present,
        String world,
        boolean hasCoordinates,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        String kind
) {
    public static AuthDestination none() {
        return new AuthDestination(false, "", false, 0, 80, 0, 0, 0, "none");
    }

    public static AuthDestination position(String world, double x, double y, double z, float yaw, float pitch, String kind) {
        if (world == null || world.isBlank()) {
            return none();
        }
        return new AuthDestination(true, world, true, x, y, z, yaw, pitch, kind);
    }

    public static AuthDestination worldOnly(String world, String kind) {
        if (world == null || world.isBlank()) {
            return none();
        }
        return new AuthDestination(true, world, false, 0, 80, 0, 0, 0, kind);
    }
}
