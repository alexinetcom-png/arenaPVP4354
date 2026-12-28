package ru.arenapvp.shahed;

import java.util.Comparator;
import java.util.List;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;

final class BlastLimiter implements Listener {
    private final Settings settings;
    // createExplosion dispatches both events synchronously on the server thread.
    private Entity source;

    BlastLimiter(Settings settings) {
        this.settings = settings;
    }

    boolean detonate(Entity drone, Location impact) {
        Entity previous = source;
        source = drone;
        try {
            boolean breakBlocks = settings.maxBlocks() > 0 && settings.radius() > 0;
            return impact.getWorld().createExplosion(drone, impact, settings.power(), false, breakBlocks);
        } finally {
            source = previous;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplosion(EntityExplodeEvent event) {
        if (!event.getEntity().equals(source)) return;
        Location center = event.getLocation();
        List<Block> blocks = event.blockList();
        double radius2 = settings.radius() * settings.radius();
        // Only narrow the vanilla list. Never add anything removed by a protection plugin.
        blocks.removeIf(b -> distance2(b, center) > radius2 || b.getType() == Material.TNT
            || b.getState(false) instanceof TileState);
        if (blocks.size() > settings.maxBlocks()) {
            blocks.sort(Comparator.comparingDouble(b -> distance2(b, center)));
            blocks.subList(settings.maxBlocks(), blocks.size()).clear();
        }
    }

    private static double distance2(Block b, Location center) {
        double x = b.getX() + 0.5 - center.getX();
        double y = b.getY() + 0.5 - center.getY();
        double z = b.getZ() + 0.5 - center.getZ();
        return x*x + y*y + z*z;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!event.getDamager().equals(source)) return;
        Entity victim = event.getEntity();
        if (settings.damage() == 0 || !(victim instanceof LivingEntity)
            || (victim instanceof Player && (!settings.damagePlayers() || !victim.getWorld().getGameRuleValue(GameRules.PVP)))) {
            event.setCancelled(true);
        } else if (event.getDamage() > settings.damage()) {
            event.setDamage(settings.damage());
        }
    }
}
