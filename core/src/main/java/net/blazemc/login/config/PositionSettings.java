package net.blazemc.login.config;

/**
 * A saved world position. {@code set=false} means the admin has not configured it.
 */
public record PositionSettings(
        boolean set,
        String world,
        double x,
        double y,
        double z,
        float yaw,
        float pitch
) {
    public static PositionSettings unset() {
        return new PositionSettings(false, "", 0.5, 80.0, 0.5, 0f, 0f);
    }

    public static PositionSettings of(String world, double x, double y, double z, float yaw, float pitch) {
        String name = world == null ? "" : world.trim();
        return new PositionSettings(!name.isEmpty(), name, x, y, z, yaw, pitch);
    }

    public PositionSettings withWorld(String worldName) {
        String name = worldName == null ? "" : worldName.trim();
        return new PositionSettings(set && !name.isEmpty(), name, x, y, z, yaw, pitch);
    }

    public boolean hasWorld() {
        return world != null && !world.isBlank();
    }
}
