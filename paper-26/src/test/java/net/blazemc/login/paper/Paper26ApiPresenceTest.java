package net.blazemc.login.paper;

import io.papermc.paper.event.player.AsyncPlayerSpawnLocationEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class Paper26ApiPresenceTest {

    @Test
    void paper26LoginAndSpawnApisExist() {
        assertNotNull(AsyncPlayerSpawnLocationEvent.class);
        assertNotNull(AsyncPlayerPreLoginEvent.class);
        assertNotNull(net.blazemc.login.paper.listener.AsyncSpawnLocationListener.class);
        assertNotNull(net.blazemc.login.paper.listener.PreLoginListener.class);
        assertNotNull(net.blazemc.login.paper.listener.FailClosedListener.class);
        assertNotNull(net.blazemc.login.paper.command.PaperBrigadierBootstrap.class);
    }
}
