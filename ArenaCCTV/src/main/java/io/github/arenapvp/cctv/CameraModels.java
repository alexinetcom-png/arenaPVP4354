package io.github.arenapvp.cctv;

import java.io.IOException;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.inventory.ItemStack;
import org.joml.Matrix4f;

final class CameraModels implements Listener {
    static final String PACK = "ArenaCCTV-1.0.0-pack.zip";

    private record Pack(UUID id, String address, byte[] hash) {}
    private record Model(BlockDisplay mount, List<BlockDisplay> fallback, ItemDisplay textured) {
        boolean valid() {
            return mount.isValid() && fallback.stream().allMatch(Display::isValid)
                    && (textured == null || textured.isValid());
        }

        void remove() {
            mount.remove();
            fallback.forEach(Display::remove);
            if (textured != null) {
                textured.remove();
            }
        }
    }

    private final ArenaCCTV plugin;
    private final Pack pack;
    private final Set<UUID> packed = new HashSet<>();
    private final Map<String, Model> models = new HashMap<>();

    CameraModels(ArenaCCTV plugin) {
        this.plugin = plugin;
        this.pack = readPack();
    }

    private Pack readPack() {
        String address = plugin.getConfig().getString("resource-pack-url", "").strip();
        if (address.isEmpty()) {
            return null;
        }
        try (var stream = plugin.getResource(PACK)) {
            URI uri = URI.create(address);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new IllegalArgumentException("Для ресурспака нужен прямой HTTPS-адрес");
            }
            if (stream == null) {
                throw new IOException("Архив не найден внутри JAR");
            }
            byte[] binary = stream.readAllBytes();
            return new Pack(UUID.nameUUIDFromBytes(binary), uri.toASCIIString(),
                    MessageDigest.getInstance("SHA-1").digest(binary));
        } catch (IOException | NoSuchAlgorithmException | IllegalArgumentException error) {
            plugin.getLogger().log(Level.WARNING, "Не настроен ресурспак ArenaCCTV. Используется обычная модель.", error);
            return null;
        }
    }

    void offer(Player player) {
        if (pack != null) {
            player.addResourcePack(pack.id(), pack.address(), pack.hash(), "Текстуры камер ArenaCCTV", false);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        offer(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        packed.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPack(PlayerResourcePackStatusEvent event) {
        if (pack == null || !pack.id().equals(event.getID())) {
            return;
        }
        Player player = event.getPlayer();
        switch (event.getStatus()) {
            case ACCEPTED, DOWNLOADED -> { return; }
            case SUCCESSFULLY_LOADED -> packed.add(player.getUniqueId());
            default -> packed.remove(player.getUniqueId());
        }
        for (Model model : models.values()) {
            visibility(player, model);
        }
    }

    private void visibility(Player player, Model model) {
        if (model.textured() == null) {
            return;
        }
        if (packed.contains(player.getUniqueId())) {
            model.fallback().forEach(entity -> player.hideEntity(plugin, entity));
            player.showEntity(plugin, model.textured());
        } else {
            model.fallback().forEach(entity -> player.showEntity(plugin, entity));
            player.hideEntity(plugin, model.textured());
        }
    }

    void refresh(Camera camera, float yaw, float pitch) {
        World world = camera.world();
        if (!CameraView.supported(camera, world)) {
            remove(camera.id());
            return;
        }
        Model model = models.get(camera.id());
        if (model != null && model.valid()) {
            return;
        }
        remove(camera.id());
        Location anchor = camera.offset(world, .71);
        anchor.setYaw(camera.face().yaw);
        BlockDisplay mount = part(anchor, Material.POLISHED_ANDESITE, -.09f, -.10f, -.23f, .18f, .20f, .25f);
        Location head = anchor.clone();
        head.setYaw(yaw);
        head.setPitch(pitch);
        var fallback = new ArrayList<BlockDisplay>();
        fallback.add(part(head, Material.LIGHT_GRAY_CONCRETE, -.22f, -.14f, -.20f, .44f, .28f, .47f));
        fallback.add(part(head, Material.GRAY_CONCRETE, -.16f, -.11f, .25f, .32f, .22f, .075f));
        fallback.add(part(head, Material.BLACK_CONCRETE, -.105f, -.085f, .315f, .21f, .17f, .038f));
        fallback.add(part(head, Material.LIGHT_BLUE_STAINED_GLASS, -.061f, -.057f, .348f, .122f, .114f, .016f));
        fallback.add(part(head, Material.REDSTONE_BLOCK, .124f, .055f, .267f, .048f, .041f, .014f));

        ItemDisplay textured = pack == null ? null : world.spawn(head, ItemDisplay.class, entity -> {
            setup(entity);
            entity.setVisibleByDefault(false);
            ItemStack item = new ItemStack(Material.SPYGLASS);
            item.editMeta(meta -> meta.setItemModel(new NamespacedKey(plugin, "camera")));
            entity.setItemStack(item);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            // The vanilla item-display renderer turns item models by another 180 degrees.
            entity.setTransformationMatrix(new Matrix4f().rotateY((float) Math.PI));
        });

        model = new Model(mount, List.copyOf(fallback), textured);
        models.put(camera.id(), model);
        for (Player player : Bukkit.getOnlinePlayers()) {
            visibility(player, model);
        }
    }

    void rotate(String id, float yaw, float pitch) {
        Model model = models.get(id);
        if (model == null) {
            return;
        }
        model.fallback().forEach(entity -> entity.setRotation(yaw, pitch));
        if (model.textured() != null) {
            model.textured().setRotation(yaw, pitch);
        }
    }

    void remove(String id) {
        Model model = models.remove(id);
        if (model != null) {
            model.remove();
        }
    }

    void close() {
        models.values().forEach(Model::remove);
        models.clear();
        packed.clear();
    }

    private static BlockDisplay part(Location location, Material material,
                                     float x, float y, float z, float w, float h, float d) {
        return location.getWorld().spawn(location, BlockDisplay.class, entity -> {
            setup(entity);
            entity.setBlock(material.createBlockData());
            entity.setTransformationMatrix(new Matrix4f().translate(x, y, z).scale(w, h, d));
        });
    }

    private static void setup(Display entity) {
        entity.setPersistent(false);
        entity.setInvulnerable(true);
        entity.setGravity(false);
        entity.setBillboard(Display.Billboard.FIXED);
        entity.setTeleportDuration(1);
    }
}
