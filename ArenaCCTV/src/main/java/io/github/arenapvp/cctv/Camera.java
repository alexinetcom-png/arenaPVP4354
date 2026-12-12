package io.github.arenapvp.cctv;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockFace;

record Camera(String id, String name, UUID worldId, int x, int y, int z, Face face, boolean restricted) {
    enum Face {
        NORTH(BlockFace.NORTH, 180f),
        EAST(BlockFace.EAST, -90f),
        SOUTH(BlockFace.SOUTH, 0f),
        WEST(BlockFace.WEST, 90f);

        final BlockFace block;
        final float yaw;

        Face(BlockFace block, float yaw) {
            this.block = block;
            this.yaw = yaw;
        }
    }

    World world() {
        return Bukkit.getWorld(worldId);
    }

    Location offset(World world, double distance) {
        return new Location(world, x + .5 + face.block.getModX() * distance, y + .5,
                z + .5 + face.block.getModZ() * distance);
    }

    Camera withRestricted(boolean newValue) {
        return new Camera(id, name, worldId, x, y, z, face, newValue);
    }
}
