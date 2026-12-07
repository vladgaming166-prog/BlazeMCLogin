package net.blazemc.login.paper.listener;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import net.blazemc.login.auth.PendingPlayer;
import net.blazemc.login.config.RestrictionSettings;
import net.blazemc.login.paper.BlazeMCLoginPlugin;
import net.blazemc.login.paper.PaperPlayers;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;

public final class RestrictionListener implements Listener {

    private static final Set<String> AUTH_COMMANDS = Set.of(
            "login", "register", "l", "reg", "log", "logout", "changepassword", "changepass", "cp",
            "bml", "bmlogin", "blazemclogin"
    );

    private final BlazeMCLoginPlugin plugin;

    public RestrictionListener(BlazeMCLoginPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean blocked(Player player) {
        if (!plugin.ready() || plugin.auth() == null) {
            return true;
        }
        if (!plugin.settings().restrictions().enabled()) {
            return false;
        }
        PendingPlayer pending = plugin.auth().pending(player.getUniqueId());
        return pending == null || pending.restricted();
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!blocked(event.getPlayer()) || !plugin.settings().restrictions().freezePlayer()) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) {
            return;
        }
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        float yaw = to.getYaw();
        float pitch = to.getPitch();
        PendingPlayer pending = plugin.auth().pending(event.getPlayer().getUniqueId());
        if (pending != null && pending.frozenWorld() != null) {
            var world = plugin.getServer().getWorld(pending.frozenWorld());
            if (world != null) {
                event.setTo(new Location(world, pending.frozenX(), pending.frozenY(), pending.frozenZ(), yaw, pitch));
                return;
            }
        }
        event.setTo(new Location(from.getWorld(), from.getX(), from.getY(), from.getZ(), yaw, pitch));
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableChat()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (!blocked(event.getPlayer()) || !plugin.settings().restrictions().disableCommands()) {
            return;
        }
        String root = RestrictionSettings.normalizeCommand(PaperPlayers.commandRoot(event.getMessage()));
        if (AUTH_COMMANDS.contains(root)) {
            return;
        }
        if (plugin.settings().restrictions().allowedCommandRoots().contains(root)) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommandSend(PlayerCommandSendEvent event) {
        addAuthCommands(event.getCommands());
        if (!blocked(event.getPlayer()) || !plugin.settings().restrictions().disableCommands()) {
            return;
        }
        Set<String> allowed = plugin.settings().restrictions().allowedCommandRoots();
        event.getCommands().removeIf(command -> {
            String root = RestrictionSettings.normalizeCommand(command);
            if (allowed.contains(root) || AUTH_COMMANDS.contains(root.toLowerCase(Locale.ROOT))) {
                return false;
            }
            return true;
        });
        addAuthCommands(event.getCommands());
    }

    private static void addAuthCommands(Collection<String> commands) {
        commands.add("login");
        commands.add("register");
        commands.add("l");
        commands.add("log");
        commands.add("reg");
        commands.add("bml");
        commands.add("bmlogin");
        commands.add("blazemclogin");
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableDrop()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && blocked(player) && plugin.settings().restrictions().disablePickup()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventory(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player && blocked(player) && plugin.settings().restrictions().disableInventory()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && blocked(player) && plugin.settings().restrictions().disableInventory()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player && blocked(player) && plugin.settings().restrictions().disableInventory()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInteractions()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBed(PlayerBedEnterEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onVehicle(VehicleEnterEvent event) {
        if (event.getEntered() instanceof Player player && blocked(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && blocked(player) && plugin.settings().restrictions().disableDamage()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDealDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player && blocked(player) && plugin.settings().restrictions().disableDamage()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && blocked(player) && plugin.settings().restrictions().disableDamage()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (blocked(event.getPlayer()) && plugin.settings().restrictions().disableInventory()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent event) {
        if (blocked(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!blocked(event.getPlayer())) {
            return;
        }
        PendingPlayer pending = plugin.auth().pending(event.getPlayer().getUniqueId());
        if (pending != null && pending.consumePluginTeleportPermit()) {
            return;
        }
        Location to = event.getTo();
        if ((event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN
                || event.getCause() == PlayerTeleportEvent.TeleportCause.UNKNOWN)
                && to != null && to.getWorld() != null && plugin.authLobby().isAuthWorld(to.getWorld())) {
            return;
        }
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (!blocked(player)) {
            return;
        }
        if (plugin.authLobby().isAuthWorld(player.getWorld())) {
            return;
        }
        PendingPlayer pending = plugin.auth().pending(player.getUniqueId());
        if (pending != null) {
            plugin.getServer().getScheduler().runTask(plugin, () -> plugin.authLobby().sendToAuthLobby(player, pending));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onRespawn(PlayerRespawnEvent event) {
        if (!blocked(event.getPlayer())) {
            return;
        }
        Location auth = plugin.authLobby().resolveAuthLobbyLocation();
        if (auth != null) {
            event.setRespawnLocation(auth);
            PendingPlayer pending = plugin.auth().pending(event.getPlayer().getUniqueId());
            if (pending != null) {
                pending.freezeAt(auth.getWorld().getName(), auth.getX(), auth.getY(), auth.getZ(),
                        auth.getYaw(), auth.getPitch());
                pending.markSentToAuthLobby();
            }
            return;
        }
        PendingPlayer pending = plugin.auth().pending(event.getPlayer().getUniqueId());
        if (pending == null || pending.frozenWorld() == null) {
            return;
        }
        var world = plugin.getServer().getWorld(pending.frozenWorld());
        if (world == null) {
            return;
        }
        event.setRespawnLocation(new Location(world, pending.frozenX(), pending.frozenY(), pending.frozenZ(),
                pending.frozenYaw(), pending.frozenPitch()));
    }
}
