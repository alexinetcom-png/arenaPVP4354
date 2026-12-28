package ru.arenapvp.pvo;

import io.papermc.paper.entity.LookAnchor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import static net.kyori.adventure.text.format.NamedTextColor.*;

/** A private screen, with one render in flight at most. Only immutable snapshots
 * enter the render queue. Matching a click uses the last frame actually sent. */
final class Monitor {
    private static final class Path {
        final int number;
        final ArrayDeque<Scope.Dot> trail=new ArrayDeque<>();
        long seen;
        Path(int n) { number=n; }
    }

    final UUID owner;
    final Station station;
    private final Location origin;
    private final Panel board;
    private final MapLink link;
    private final ArenaPVO plugin;
    private final Plotter painter=new Plotter();
    private final Map<Object,Path> traces=new IdentityHashMap<>();
    private final Map<Integer,Flights.Track> targets=new HashMap<>();
    private GroundMap terrain=new GroundMap();
    private int zoom,sequence,page;
    private long redraw,nextClick;
    private Scope rendering,visible;
    private CompletableFuture<List<ScreenPixels.Patch>> pending;
    private boolean sent;

    Monitor(ArenaPVO plugin,Player p,Station station,Panel board,MapLink link,long now) {
        this.plugin=plugin;
        this.station=station;
        this.owner=p.getUniqueId();
        this.origin=p.getLocation();
        this.board=board;
        this.link=link;
        nextClick=now+5;
    }
    boolean here(Player p) {
        return p!=null && p.getWorld().getUID().equals(station.world()) && p.isOnline() && !p.isDead()
            && origin.distanceSquared(p.getLocation())<2.25 && station.nearby(p.getLocation());
    }

    private Panel.Pixel aim(Player p) {
        Location eye=p.getEyeLocation();
        return board.aim(eye.toVector(),eye.getDirection());
    }

    boolean ready(long now) {return pending==null && now>=redraw;}

    void flush(Player p) throws ReflectiveOperationException {
        if(pending==null || !pending.isDone()) return;
        List<ScreenPixels.Patch> pixels=pending.join();
        pending=null;
        link.show(p,board,pixels,!sent);
        visible=rendering;
        if(!sent) {
            sent=true;
            p.lookAt(board.x(),board.y(),board.z(),LookAnchor.EYES);
        }
    }

    void update(Player p,long now,List<Flights.Echo> snapshot,Executor worker) {
        int max=plugin.settings.radius(),radius=Grid.zoom(max,zoom);
        terrain.advance(p.getWorld(),station,radius);
        ArrayList<Scope.Contact> contacts=new ArrayList<>();
        targets.clear();
        for (var echo:snapshot) {
            Location pos=echo.point();
            if(!station.within(pos,max)) continue;
            var target=echo.track();
            Path path=traces.computeIfAbsent(target.id(),ignored -> new Path(++sequence));
            targets.put(path.number,target);
            double dx=pos.getX()-station.x()-.5,dz=pos.getZ()-station.z()-.5;
            contacts.add(new Scope.Contact(path.number,target.label(),target.rocket(),plugin.engaged(target),
                dx,dz,pos.getBlockY(),List.copyOf(path.trail)));
            if(path.seen==0 || now/5!=path.seen/5) {
                if(path.trail.size()>=10) path.trail.removeLast();
                path.trail.addFirst(new Scope.Dot(dx,dz));
            }
            path.seen=now;
        }
        traces.values().removeIf(t -> t.seen!=now);
        contacts.sort(Comparator.comparingInt(Scope.Contact::id));
        page=Math.min(page,Math.max(0,(contacts.size()-1)/Scope.ROWS));
        var mag=plugin.ammo(station);
        int[] ammo=new int[4];
        for(int i=0;i<4;i++)ammo[i]=(int)((mag.waitFor(i,now)+19)/20);
        Scope scope=new Scope(now,radius,max,station.x(),station.z(),page,List.copyOf(contacts),
            ammo,(int)((mag.delay(now)+19)/20),terrain.image(),0,0).pointing(aim(p));
        rendering=scope;
        pending=CompletableFuture.supplyAsync(()->painter.paint(scope),worker);
        redraw=now+Math.clamp(plugin.getConfig().getInt("screen-ticks",2),2,10);
    }

    boolean press(Player p,long now) {
        if (!sent || now<nextClick) return false;
        int choice=visible.hit(aim(p));
        nextClick=now+4;
        int old=zoom;
        switch (choice) {
            case Scope.CLOSE -> {return true;}
            case Scope.IN -> {if(visible.radius()>16)zoom++;}
            case Scope.OUT -> zoom=Math.max(0,zoom-1);
            case Scope.RESET -> zoom=0;
            case Scope.PREV -> page=Math.max(0,visible.page()-1);
            case Scope.NEXT -> page=Math.min(visible.pages()-1,visible.page()+1);
            case 0 -> {return false;}
            default -> {
                Flights.Track t=targets.get(choice);
                if (t==null) plugin.note(p,"Цель больше не видна.",YELLOW);
                else plugin.fire(p,station,t);
            }
        }
        if(old!=zoom)terrain=new GroundMap();
        redraw=now;
        return false;
    }

    void hide(Player p,boolean restore) throws ReflectiveOperationException {
        if (pending!=null) pending.cancel(false);
        if(p==null || !p.isOnline()) return;
        link.hide(p);
        if(restore && sent && here(p)) {
            var old=p.getEyeLocation().add(origin.getDirection().multiply(4));
            p.lookAt(old.getX(),old.getY(),old.getZ(),LookAnchor.EYES);
        }
    }
}
