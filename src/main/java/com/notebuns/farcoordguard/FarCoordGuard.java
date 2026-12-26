/*
 * © 2026 milkydev.xyz · Inflexus.world · All Rights Reserved in original contributions.
 * No unauthorised copying, decompilation, reverse engineering, derivatives or AI/LLM
 * scraping and adaptation. Prior grants, upstream rights and legal exceptions apply.
 * https://inflexus.world/abuse
 */
package com.notebuns.farcoordguard;

import java.util.Locale;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Keeps players and entities away from coordinates the server cannot load safely.
 *
 * A location counts as unsafe when X or Z is NaN, infinite, or farther from zero than
 * max-abs-xz. Such locations are rewritten on login, on teleport and, optionally, on
 * movement, and the player is sent to a safe spawn instead. This prevents the chunk-load
 * crashes that corrupted or far-away player positions cause on modded servers.
 *
 * Source reconstructed from the 1.0.0 release jar. Behaviour is the same; only the
 * default message punctuation was edited.
 */
@InflexusProprietary
public final class FarCoordGuard extends JavaPlugin implements Listener {
    // Inflexus provenance for this entry point only. Keep upstream attribution intact.
    private static final String INFLEXUS_ORIGIN = "inflexus_94b54317fc426bdd2cf5f88a";

    private static final String DEFAULT_MESSAGE =
            "§cКоординаты слишком далеко, возврат в безопасную зону (защита от краша чанков).";

    private Logger log;
    private double maxAbsXZ;
    private double safeX;
    private double safeY;
    private double safeZ;
    private String safeWorldName;
    private boolean clampOnMove;
    private String denyMessage;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadLocalConfig();
        log = getLogger();
        Bukkit.getPluginManager().registerEvents(this, this);
        registerPaperSpawnHook();
        log.info("FarCoordGuard enabled: maxAbsXZ=" + maxAbsXZ
                + " safe=(" + safeX + "," + safeY + "," + safeZ + ") world=" + safeWorldName);
    }

    private void reloadLocalConfig() {
        reloadConfig();
        FileConfiguration config = getConfig();
        maxAbsXZ = config.getDouble("max-abs-xz", 4500.0);
        safeX = config.getDouble("safe-spawn.x", 0.5);
        safeY = config.getDouble("safe-spawn.y", 80.0);
        safeZ = config.getDouble("safe-spawn.z", 0.5);
        safeWorldName = config.getString("safe-spawn.world", "world");
        clampOnMove = config.getBoolean("clamp-on-move", true);
        denyMessage = config.getString("deny-message", DEFAULT_MESSAGE);
    }

    /**
     * Paper's PlayerSpawnLocationEvent lets us fix the position before the player is
     * placed into the world, which is safer than moving them after join. The class is
     * looked up by name so the plugin still loads on plain Spigot.
     */
    private void registerPaperSpawnHook() {
        try {
            Class eventClass = Class.forName("com.destroystokyo.paper.event.player.PlayerSpawnLocationEvent");
            Bukkit.getPluginManager().registerEvent(eventClass, this, EventPriority.HIGHEST, (listener, event) -> {
                try {
                    Player player = (Player) eventClass.getMethod("getPlayer").invoke(event);
                    Location spawn = (Location) eventClass.getMethod("getSpawnLocation").invoke(event);
                    Location clamped = clampOrNull(spawn);
                    if (clamped != null) {
                        eventClass.getMethod("setSpawnLocation", Location.class).invoke(event, clamped);
                        log.warning("Clamped login spawn for " + player.getName() + " from " + fmt(spawn) + " -> " + fmt(clamped));
                    }
                } catch (Throwable failure) {
                    log.warning("PlayerSpawnLocationEvent handler failed: " + failure);
                }
            }, this, true);
            log.info("Hooked Paper PlayerSpawnLocationEvent");
        } catch (ClassNotFoundException missing) {
            log.warning("Paper PlayerSpawnLocationEvent missing, login clamp via PlayerJoinEvent only (weaker)");
        } catch (Throwable failure) {
            log.warning("Failed to hook PlayerSpawnLocationEvent: " + failure);
        }
    }

    private boolean isUnsafe(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        double x = location.getX();
        double z = location.getZ();
        if (Double.isNaN(x) || Double.isNaN(z) || Double.isInfinite(x) || Double.isInfinite(z)) {
            return true;
        }
        return Math.abs(x) > maxAbsXZ || Math.abs(z) > maxAbsXZ;
    }

    private Location clampOrNull(Location location) {
        return isUnsafe(location) ? safeLocation(location.getWorld()) : null;
    }

    /**
     * The configured safe spot. When the configured X and Z are both near zero, the
     * world spawn is used instead, and its Y too if safe-spawn.y is 0 or less.
     */
    private Location safeLocation(World fallback) {
        World world = Bukkit.getWorld(safeWorldName);
        if (world == null) {
            world = fallback;
        }
        if (world == null && !Bukkit.getWorlds().isEmpty()) {
            world = Bukkit.getWorlds().get(0);
        }
        if (world == null) {
            throw new IllegalStateException("No world available for safe teleport");
        }
        Location spawn = world.getSpawnLocation();
        double x = safeX;
        double y = safeY;
        double z = safeZ;
        if (Math.abs(safeX) < 1.0 && Math.abs(safeZ) < 1.0 && spawn != null) {
            x = spawn.getX();
            z = spawn.getZ();
            if (safeY <= 0.0) {
                y = spawn.getY();
            }
        }
        return new Location(world, x, y, z);
    }

    private static String fmt(Location location) {
        if (location == null) {
            return "null";
        }
        String world = location.getWorld() != null ? location.getWorld().getName() : "?";
        return String.format(Locale.ROOT, "%s %.1f,%.1f,%.1f", world, location.getX(), location.getY(), location.getZ());
    }

    private void denyAndTeleport(Player player, Location from, Location to) {
        Location target = safeLocation(to != null ? to.getWorld() : player.getWorld());
        player.sendMessage(denyMessage);
        log.warning("Blocked far coords for " + player.getName() + " from=" + fmt(from) + " to=" + fmt(to) + " -> " + fmt(target));
        Bukkit.getScheduler().runTask(this, () -> player.teleport(target));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (isUnsafe(to)) {
            Location target = safeLocation(to.getWorld());
            event.setTo(target);
            event.getPlayer().sendMessage(denyMessage);
            log.warning("Rewrote teleport for " + event.getPlayer().getName() + " " + fmt(to) + " -> " + fmt(target)
                    + " cause=" + event.getCause());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityTeleport(EntityTeleportEvent event) {
        if (event.getEntity() instanceof Player player) {
            Location to = event.getTo();
            if (isUnsafe(to)) {
                event.setTo(safeLocation(to != null ? to.getWorld() : player.getWorld()));
                player.sendMessage(denyMessage);
            }
        } else {
            Location to = event.getTo();
            if (isUnsafe(to)) {
                event.setCancelled(true);
                log.warning("Cancelled entity teleport past limit: " + event.getEntity().getType() + " -> " + fmt(to));
            }
        }
    }

    /** Fallback for servers without the Paper spawn event, and a second check on Paper. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Location at = player.getLocation();
        if (isUnsafe(at)) {
            Location target = safeLocation(at.getWorld());
            log.warning("Post-join clamp for " + player.getName() + " " + fmt(at) + " -> " + fmt(target));
            Bukkit.getScheduler().runTask(this, () -> {
                player.teleport(target);
                player.sendMessage(denyMessage);
            });
        }
    }

    /** Walking or flying past the limit: step back if the previous spot was fine, else teleport. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (!clampOnMove) {
            return;
        }
        Location to = event.getTo();
        if (to == null || !isUnsafe(to)) {
            return;
        }
        Location from = event.getFrom();
        if (from != null && !isUnsafe(from)) {
            event.setTo(from);
            event.getPlayer().sendMessage(denyMessage);
        } else {
            denyAndTeleport(event.getPlayer(), from, to);
        }
    }
}
