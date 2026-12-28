package ru.arenapvp.shahed;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.joml.Matrix4f;

final class DroneModel {
    // All parts share a local pivot at the nose. Local -Z points towards the tail.
    private record Part(Material type, Matrix4f transform) {
        Part(Material type, float x, float y, float z, float w, float h, float l, float angle) {
            this(type, new Matrix4f().translation(x, y, z).rotateY(angle)
                .scale(w, h, l).translate(-.5f, -.5f, -.5f));
        }
    }

    private static final List<Part> SHAPE = List.of(
        new Part(Material.GRAY_CONCRETE, 0, 0, -.26f, .22f, .22f, .30f, 0),
        new Part(Material.SMOOTH_QUARTZ, 0, 0, -1.12f, .32f, .32f, 1.48f, 0),
        new Part(Material.ORANGE_CONCRETE, 0, 0, -.55f, .33f, .33f, .11f, 0),
        new Part(Material.LIGHT_GRAY_CONCRETE, 0, -.02f, -1.59f, 1.87f, .13f, .68f, 0),
        new Part(Material.SMOOTH_QUARTZ, .72f, 0, -1.30f, .43f, .14f, 1.73f, -.79f),
        new Part(Material.SMOOTH_QUARTZ, -.72f, 0, -1.30f, .43f, .14f, 1.73f, .79f),
        new Part(Material.RED_CONCRETE, 1.30f, .12f, -1.83f, .075f, .39f, .38f, 0),
        new Part(Material.LIME_CONCRETE, -1.30f, .12f, -1.83f, .075f, .39f, .38f, 0),
        new Part(Material.POLISHED_DEEPSLATE, 0, 0, -1.97f, .24f, .24f, .33f, 0)
    );

    private final List<BlockDisplay> parts = new ArrayList<>(SHAPE.size());
    private BlockDisplay nose;
    private int period;
    private int phase;

    static BlockDisplay anchor(Location at) {
        return at.getWorld().spawn(at, BlockDisplay.class, display -> {
            display.setPersistent(false);
            display.setGravity(false);
            display.setInvulnerable(true);
            display.setTeleportDuration(1);
        });
    }

    void spawn(Location at, int interval) {
        period = interval;
        nose = anchor(at);
        if (!nose.isValid()) throw new IllegalStateException("Сервер отклонил создание камеры");
        // Spread bursts of visual updates over different ticks.
        phase = Math.floorMod(nose.getEntityId(), period);
        for (Part part : SHAPE) {
            BlockDisplay block = at.getWorld().spawn(at, BlockDisplay.class, display -> {
                display.setPersistent(false);
                display.setGravity(false);
                display.setInvulnerable(true);
                display.setBlock(part.type.createBlockData());
                display.setTransformationMatrix(part.transform);
                display.setTeleportDuration(period);
                display.setViewRange(1.0f);
            });
            parts.add(block);
            if (!block.isValid()) throw new IllegalStateException("Сервер отклонил создание BlockDisplay");
        }
    }

    BlockDisplay nose() {
        return nose;
    }

    boolean move(Location at, int tick) {
        if (!nose.teleport(at)) return false;
        if ((tick + phase) % period == 0) {
            for (BlockDisplay part : parts) {
                if (!part.isValid() || !part.teleport(at)) return false;
            }
        }
        return true;
    }

    boolean impact(Location at) {
        parts.forEach(Entity::remove);
        parts.clear();
        return nose.teleport(at);
    }

    void trail(Location at, int tick, boolean boost, boolean sound) {
        if ((tick + phase) % 4 != 0) return;
        World world = at.getWorld();
        Location tail = at.clone().subtract(at.getDirection().multiply(2.2));
        world.spawnParticle(Particle.SMOKE, tail, 2, .045, .045, .045, .005);
        if (boost) world.spawnParticle(Particle.SMALL_FLAME, tail, 1, .02, .02, .02, 0);
        if (sound && (tick + phase) % 16 == 0) {
            world.playSound(tail, Sound.ENTITY_BEE_LOOP, SoundCategory.NEUTRAL, .8f, boost ? 1.55f : 1.2f);
        }
    }

    void remove() {
        if (nose != null) nose.remove();
        parts.forEach(Entity::remove);
        parts.clear();
    }
}
