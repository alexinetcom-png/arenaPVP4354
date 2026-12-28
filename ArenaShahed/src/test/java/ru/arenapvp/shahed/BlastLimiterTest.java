package ru.arenapvp.shahed;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.ExplosionResult;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BlastLimiterTest {
    private final World world = mock(World.class);
    private final Location center = new Location(world, .5, .5, .5);
    private final BlockDisplay drone = mock(BlockDisplay.class);
    private final YamlConfiguration config = new YamlConfiguration();

    private Block block(int x, int y, int z, Material type) {
        Block b = mock(Block.class);
        when(b.getX()).thenReturn(x);
        when(b.getY()).thenReturn(y);
        when(b.getZ()).thenReturn(z);
        when(b.getType()).thenReturn(type);
        return b;
    }

    @Test void limitsDirectDamageAndSkipsContainersAndTnt() {
        BlastLimiter limiter = new BlastLimiter(Settings.read(config));
        Block tnt = block(0,0,0, Material.TNT);
        Block chest = block(1,0,0, Material.CHEST);
        TileState state = mock(TileState.class);
        when(chest.getState(false)).thenReturn(state);
        List<Block> blocks = new ArrayList<>(List.of(tnt, chest));
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                blocks.add(block(x, 1, z, Material.GLASS));
        var event = new EntityExplodeEvent(drone, center, blocks, 1, ExplosionResult.DESTROY);
        EntityDamageByEntityEvent damage = mock(EntityDamageByEntityEvent.class);
        LivingEntity victim = mock(LivingEntity.class);
        when(damage.getDamager()).thenReturn(drone);
        when(damage.getEntity()).thenReturn(victim);
        when(damage.getDamage()).thenReturn(32.0);
        when(world.createExplosion(drone, center, 3.2f, false, true)).thenAnswer(inv -> {
            limiter.onExplosion(event);
            limiter.onDamage(damage);
            return true;
        });
        assertTrue(limiter.detonate(drone, center));
        assertEquals(14, blocks.size());
        assertFalse(blocks.contains(tnt));
        assertFalse(blocks.contains(chest));
        for (Block b : blocks) assertTrue(b.getX()*b.getX() + 1 + b.getZ()*b.getZ() <= 6.25);
        verify(damage).setDamage(12.0);
        blocks.add(tnt);
        limiter.onExplosion(event);
        assertEquals(15, blocks.size(), "Events outside this drone's explosion must stay untouched");
    }

    @Test void zeroBlocksDisablesVanillaBlockDamageAndNeverIgnites() {
        config.set("explosion.max-blocks", 0);
        BlastLimiter limiter = new BlastLimiter(Settings.read(config));
        limiter.detonate(drone, center);
        verify(world).createExplosion(drone, center, 3.2f, false, false);
    }

    @Test void boundsInvalidSettings() {
        config.set("explosion.power", 500);
        config.set("explosion.block-radius", Double.NaN);
        config.set("flight.model-interval", 0);
        config.set("max-active", Integer.MAX_VALUE);
        Settings s = Settings.read(config);
        assertEquals(4, s.power());
        assertEquals(2.5, s.radius());
        assertEquals(1, s.modelInterval());
        assertEquals(12, s.maxActive());
    }
}
