package ru.arenapvp.pvo;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;

/** Only the server knows which flight belongs to a button in this player's current dialog. */
final class ConsoleMenu {
    static final UUID PACK=UUID.fromString("6a7fc3eb-c247-48cf-836f-000f91036130");
    static final String ART="https://raw.githubusercontent.com/alexinetcom-png/arenaPVP4354/arena-pvo-downloads/ArenaPVO-HD-1.3.0.zip";
    static final String HASH="d5415940ad9f1fc41eeefc099d7ad5b0184b0888";
    private final ArenaPVO plugin;
    final UUID owner;
    final Station station;
    final String prefix="console/"+UUID.randomUUID()+"/";
    private final ActionButton exit;
    private final Map<Object,Integer> numbers=new IdentityHashMap<>();
    private final Map<Integer,Flights.Track> active=new HashMap<>();
    private boolean hd;
    private final boolean loaded;
    private int sequence,zoom,page,pages;
    private long nextDraw,nextClick,until;
    private Component status;

    ConsoleMenu(ArenaPVO plugin,Player player,Station s,boolean loaded) {
        this.plugin=plugin;
        this.station=s;
        this.owner=player.getUniqueId();
        this.hd=this.loaded=loaded;
        exit=ActionButton.create(Component.text("Закрыть   [Esc]"),null,140,
            DialogAction.customClick(Key.key("arenapvo",prefix+"exit"),null));
    }

    static void offerPack(Player p) {
        p.addResourcePack(PACK,ART,HexFormat.of().parseHex(HASH),
            "Радар ПВО HD • 610 КБ. Прими для гладкой графики. При отказе откроется упрощённая карта.",false);
    }

    boolean ready(long now) {return now>=nextDraw;}
    boolean accept(long now) {
        if(now<nextClick)return false;
        nextClick=now+3;
        return true;
    }

    void feedback(String msg,NamedTextColor color,long now) {
        status=Component.text(msg.split(" • осталось")[0],color);
        until=now+34;
        nextDraw=now;
    }

    void click(Player p,String action,long now) {
        switch(action) {
            case "in" -> {if(Grid.zoom(plugin.settings.radius(),zoom)>16)zoom++;}
            case "out" -> zoom=Math.max(0,zoom-1);
            case "reset" -> zoom=0;
            case "back" -> page=Math.max(0,page-1);
            case "next" -> page=Math.min(pages-1,page+1);
            case "hd" -> {if(loaded)hd=!hd;}
            default -> {
                if(!action.startsWith("target/") || action.length()>17) return;
                int id;
                try { id=Integer.parseInt(action.substring(7)); }
                catch(NumberFormatException ex) { return; }
                Flights.Track t=active.get(id);
                if(t==null) feedback("Цель больше не видна.",NamedTextColor.YELLOW,now);
                else plugin.fire(p,station,t);
            }
        }
    }

    void draw(Player p,long now,List<Flights.Echo> snapshot) {
        int max=plugin.settings.radius(),radius=Grid.zoom(max,zoom);
        var dots=new ArrayList<MenuView.Contact>();
        active.clear();
        for(var echo:snapshot) {
            var pos=echo.point();
            if(!station.within(pos,max)) continue;
            var t=echo.track();
            int id=numbers.computeIfAbsent(t.id(),ignored->++sequence);
            active.put(id,t);
            dots.add(new MenuView.Contact(id,t.label(),t.rocket(),plugin.engaged(t),
                pos.getX()-station.x()-.5,pos.getZ()-station.z()-.5,pos.getBlockY()));
        }
        numbers.values().removeIf(id->!active.containsKey(id));
        dots.sort(Comparator.comparingInt(MenuView.Contact::id));
        pages=MenuView.pages(dots.size());
        page=Math.min(pages-1,page);
        Magazine mag=plugin.ammo(station);
        int[] ammo=new int[4];
        for(int i=0;i<4;i++)ammo[i]=(int)((mag.waitFor(i,now)+19)/20);
        var view=new MenuView(prefix,now,radius,max,page,dots,ammo,(int)((mag.delay(now)+19)/20),
            hd,plugin.packAllowed()||loaded);
        Component title=now<until ? status : Component.text("ПВО",TextColor.color(0x43fada))
            .append(Component.text("   /   ",TextColor.color(0x82a4ae)))
            .append(Component.text("Радар     "+radius+" бл.",NamedTextColor.WHITE))
            .append(Component.text("    •    ЛКМ по цели",TextColor.color(0xb4cbd3)));
        var base=DialogBase.builder(title).pause(false).canCloseWithEscape(true)
            .afterAction(DialogBase.DialogAfterAction.NONE)
            .body(List.of(DialogBody.plainMessage(view.body(),304))).build();
        var dialog=Dialog.create(factory->factory.empty().base(base).type(DialogType.notice(exit)));
        p.showDialog(dialog);
        nextDraw=now+Math.clamp(plugin.getConfig().getInt("screen-ticks",3),3,10);
    }
}
