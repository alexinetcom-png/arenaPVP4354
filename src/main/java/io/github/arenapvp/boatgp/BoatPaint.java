package io.github.arenapvp.boatgp;

import java.io.IOException;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.joml.Matrix4f;

final class BoatPaint implements Listener {
    private static final String PACK = "BoatGP-1.2.0-resource-pack.zip";

    private record Pack(UUID id, String url, byte[] hash) {}
    private record Panels(Livery drawing, TextDisplay[] sides) {}

    private final BoatGP plugin;
    private final Pack pack;
    private final Set<UUID> viewers = new HashSet<>();
    private final Map<UUID, Panels> panels = new HashMap<>();

    BoatPaint(BoatGP plugin) {
        this.plugin = plugin;
        this.pack = readPack();
        for (Player player : Bukkit.getOnlinePlayers()) {
            offer(player);
        }
    }

    private Pack readPack() {
        String url = plugin.getConfig().getString("livery-pack-url", "").strip();
        if (url.isEmpty()) {
            return null;
        }
        try (var file = plugin.getResource(PACK)) {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
                plugin.getLogger().warning("Для livery-pack-url укажи прямую HTTPS-ссылку на ресурспак.");
                return null;
            }
            if (file == null) {
                throw new IOException("Ресурспак отсутствует в JAR");
            }
            byte[] binary = file.readAllBytes();
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(binary);
            return new Pack(UUID.nameUUIDFromBytes(binary), uri.toASCIIString(), hash);
        } catch (IOException | NoSuchAlgorithmException | IllegalArgumentException error) {
            plugin.getLogger().log(Level.WARNING, "Не удалось настроить ресурспак BoatGP.", error);
            return null;
        }
    }

    boolean configured() {
        return pack != null;
    }

    private void offer(Player player) {
        if (pack != null) {
            player.addResourcePack(pack.id(), pack.url(), pack.hash(), "Ливреи лодок BoatGP", false);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        offer(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        viewers.remove(id);
        remove(id);
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        if (pack == null || !pack.id().equals(event.getID())) {
            return;
        }
        Player player = event.getPlayer();
        switch (event.getStatus()) {
            case SUCCESSFULLY_LOADED -> {
                viewers.add(player.getUniqueId());
                for (Panels current : panels.values()) {
                    for (TextDisplay display : current.sides()) {
                        if (display != null) {
                            player.showEntity(plugin, display);
                        }
                    }
                }
            }
            case ACCEPTED, DOWNLOADED -> { }
            default -> {
                viewers.remove(player.getUniqueId());
                for (Panels current : panels.values()) {
                    for (TextDisplay display : current.sides()) {
                        if (display != null) {
                            player.hideEntity(plugin, display);
                        }
                    }
                }
            }
        }
    }

    void update(UUID driver, Boat boat, Livery livery) {
        if (livery == null || viewers.isEmpty()) {
            remove(driver);
            return;
        }
        Panels current = panels.get(driver);
        if (current == null || !current.drawing().equals(livery)) {
            remove(driver);
            current = new Panels(livery, new TextDisplay[2]);
            panels.put(driver, current);
        }
        for (int side = 0; side < current.sides().length; side++) {
            if (!livery.hasPaint(side)) {
                continue;
            }
            Location position = panelPosition(boat, side);
            TextDisplay display = current.sides()[side];
            if (display == null || !display.isValid() || display.getWorld() != position.getWorld()) {
                if (display != null) {
                    display.remove();
                }
                current.sides()[side] = spawn(position, livery, side);
            } else if (!position.equals(display.getLocation())) {
                display.teleport(position);
            }
        }
    }

    private static Location panelPosition(Boat boat, int side) {
        Location position = boat.getLocation();
        float yaw = position.getYaw();
        double angle = Math.toRadians(yaw);
        double direction = side == 0 ? 1 : -1;
        double offset = 0.675 * direction;
        position.add(Math.cos(angle) * offset, 0.24, Math.sin(angle) * offset);
        position.setYaw(yaw - 90 * (float) direction);
        position.setPitch(0);
        return position;
    }

    private TextDisplay spawn(Location position, Livery livery, int side) {
        TextDisplay display = position.getWorld().spawn(position, TextDisplay.class, entity -> {
            entity.setVisibleByDefault(false);
            entity.setPersistent(false);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setShadowed(false);
            entity.setSeeThrough(false);
            entity.setDefaultBackground(false);
            entity.setBackgroundColor(Color.fromARGB(0));
            entity.setLineWidth(240);
            entity.setTeleportDuration(1);
            entity.setTransformationMatrix(new Matrix4f().scale(0.35f, 0.18f, 1));
            entity.text(livery.render(side));
        });
        for (UUID id : viewers) {
            Player viewer = Bukkit.getPlayer(id);
            if (viewer != null) {
                viewer.showEntity(plugin, display);
            }
        }
        return display;
    }

    void remove(UUID driver) {
        Panels previous = panels.remove(driver);
        if (previous != null) {
            for (TextDisplay display : previous.sides()) {
                if (display != null) {
                    display.remove();
                }
            }
        }
    }

    void clear() {
        for (UUID driver : Set.copyOf(panels.keySet())) {
            remove(driver);
        }
        viewers.clear();
    }
}
