package ru.arenapvp.pvo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import static net.kyori.adventure.text.format.NamedTextColor.*;

final class Radar implements InventoryHolder {
    private static final String[] TUBES = {"СЗ", "СВ", "ЮЗ", "ЮВ"};
    private record Icon(Material type, NamedTextColor color, String name, List<String> lore, int count) {
        Icon(Material material, NamedTextColor color, String name, String... lines) {
            this(material, color, name, List.of(lines), 1);
        }
        ItemStack stack() {
            ItemStack item = ItemStack.of(type, count);
            item.editMeta(meta -> {
                meta.displayName(Component.text(name,color).decoration(TextDecoration.ITALIC,false));
                meta.lore(lore.stream().map(s -> (Component)Component.text(s,GRAY)
                    .decoration(TextDecoration.ITALIC,false)).toList());
            });
            return item;
        }
    }

    private static final Icon BORDER = new Icon(Material.BLACK_STAINED_GLASS_PANE,DARK_GRAY," ");
    private static final Icon EMPTY = new Icon(Material.CYAN_STAINED_GLASS_PANE,DARK_AQUA,"Чисто");
    private static final Icon AXIS = new Icon(Material.GREEN_STAINED_GLASS_PANE,GREEN,"Чисто");
    private static final Icon ORIGIN = new Icon(Material.LODESTONE,AQUA,"Ваша установка","Север сверху • восток справа");
    private static final Icon FREE = new Icon(Material.GRAY_STAINED_GLASS_PANE,GRAY,"Нет цели");
    private final ArenaPVO plugin;
    final Station station;
    final UUID owner;
    private final Inventory inv;
    private final Icon[] last = new Icon[54];
    private final Map<Integer,List<Flights.Track>> choices = new HashMap<>();
    private final Map<Object,Integer> ids = new IdentityHashMap<>();
    private List<Flights.Track> focus;
    private int sequence, zoom, page, pages;
    private long nextClick;

    Radar(ArenaPVO plugin, Station station, Player p) {
        this.plugin = plugin;
        this.station = station;
        owner = p.getUniqueId();
        inv = Bukkit.createInventory(this,54,Component.text("ПВО  •  Радар     ↑ Север", DARK_AQUA));
        for (int i=0; i<5; i++) {
            put(i*9+1,BORDER);
            put(i*9+7,BORDER);
        }
        put(9,new Icon(Material.SPYGLASS,AQUA,"＋ Приблизить","Уменьшить область карты"));
        put(18,new Icon(Material.ENDER_EYE,AQUA,"− Отдалить","Увеличить область карты"));
        put(27,new Icon(Material.BOOK,GOLD,"Как выбрать цель","Красная пыль — дрон","Фейерверк — ракета",
            "Красный блок — группа целей","Жёлтая стрелка — уже в работе","Клик по метке запускает перехватчик",
            "Для группы выбери цель справа"));
        put(53,new Icon(Material.BARRIER,RED,"Закрыть","Перехватчики продолжат полёт"));
    }

    @Override public Inventory getInventory() { return inv; }

    private void put(int slot, Icon icon) {
        if (icon.equals(last[slot])) return;
        last[slot] = icon;
        inv.setItem(slot,icon.stack());
    }

    private record Blip(Flights.Track track, int number, int slot, Icon icon) {}

    private Blip mark(Flights.Echo echo, int range) {
        Flights.Track t = echo.track();
        Location loc = echo.point();
        double x = loc.getX()-station.x()-.5, z=loc.getZ()-station.z()-.5;
        int n = ids.computeIfAbsent(t.id(),ignored -> ++sequence);
        boolean busy = plugin.engaged(t);
        Material type = busy ? Material.SPECTRAL_ARROW : t.rocket() ? Material.FIREWORK_ROCKET : Material.REDSTONE;
        String where = Grid.direction(x,z) + " • " + Math.round(Math.hypot(x,z)) + " бл. • Y " + loc.getBlockY();
        var icon = new Icon(type,busy ? YELLOW : RED, "№" + n + "  " + t.label(), where,
                "X " + loc.getBlockX() + "   Z " + loc.getBlockZ(),
                busy ? "Перехватчик уже в пути" : "ЛКМ или ПКМ • запустить перехватчик");
        return new Blip(t,n,Grid.slot(x,z,range),icon);
    }

    void render(List<Flights.Echo> snapshot, long now) {
        int max = plugin.settings.radius(), range = Grid.zoom(max,zoom);
        List<Blip> all = new ArrayList<>();
        Map<Integer,List<Blip>> cells = new HashMap<>();
        Map<Object,Blip> alive = new IdentityHashMap<>();
        choices.clear();
        for (Flights.Echo echo : snapshot) {
            if (!station.within(echo.point(),max)) continue;
            Blip b = mark(echo,range);
            all.add(b);
            alive.put(b.track.id(), b);
            if (b.slot>=0) cells.computeIfAbsent(b.slot,k -> new ArrayList<>()).add(b);
        }
        ids.keySet().removeIf(t -> !alive.containsKey(t));
        all.sort(Comparator.comparingInt(Blip::number));
        int onMap=0;
        for (int row=0; row<5; row++) for (int col=2; col<=6; col++) {
            int slot=row*9+col;
            List<Blip> group=cells.get(slot);
            if (group==null) {
                put(slot,slot==22 ? ORIGIN : (row==2 || col==4) ? AXIS : EMPTY);
            } else {
                onMap += group.size();
                if (group.size()==1) put(slot, group.getFirst().icon);
                else put(slot,new Icon(Material.REDSTONE_BLOCK,RED,"Целей в секторе • " + group.size(),
                        List.of("Кликни, затем выбери цель справа"),Math.min(group.size(),64)));
                choices.put(slot,group.stream().map(Blip::track).toList());
            }
        }
        put(0,new Icon(Material.COMPASS,AQUA,"Радиус карты • " + range/16 + " чанк. ("+ range + " бл.)",
            "На карте " + onMap + " • всего " + all.size(),"Центр " + Station.coords(station.x(),station.y(),station.z()),
            "Список справа охватывает все " + max/16 + " чанк."));
        List<Blip> list = all;
        if (focus != null) {
            list = new ArrayList<>();
            for (var t : focus) if (alive.containsKey(t.id())) list.add(alive.get(t.id()));
            if (list.isEmpty()) { focus=null; page=0; list=all; }
        }
        pages = Math.max(1,(list.size()+4)/5);
        page = Math.min(page,pages-1);
        for (int i=0; i<5; i++) {
            int slot = i*9+8, index = page*5+i;
            if (index >= list.size()) { put(slot,FREE); continue; }
            Blip b = list.get(index);
            put(slot,b.icon);
            choices.put(slot,List.of(b.track));
        }
        put(36,new Icon(focus==null ? Material.MAP : Material.WRITABLE_BOOK,AQUA,
            focus==null ? "Обзор • все цели" : "Выбрана группа • " + list.size(),
            "Сбросить выбор и масштаб", "Показать все цели справа"));
        put(50,new Icon(Material.PAPER,YELLOW,(focus==null ? "Все цели" : "Группа") + " • " + (page+1) + "/" + pages,
            "Выбирай цели в правом столбце","Клик для возврата к полному списку"));
        put(51,page>0 ? new Icon(Material.ARROW,AQUA,"← Назад") : BORDER);
        put(52,page+1<pages ? new Icon(Material.ARROW,AQUA,"Вперёд →") : BORDER);
        Magazine mag = plugin.ammo(station);
        for (int i=0; i<4; i++) {
            long ticks = mag.waitFor(i,now);
            String name = "Пуск " + TUBES[i] + " • ";
            put(45+i,ticks==0 ? new Icon(Material.LIME_DYE,GREEN,name+"готов")
                : new Icon(Material.GRAY_DYE,GRAY,name+((ticks+19)/20)+" с"));
        }
        long wait = mag.delay(now);
        put(49,new Icon(Material.CLOCK,wait>0 ? GOLD : AQUA,"Запас • " + mag.count(now) + "/4",
            wait>0 ? "Пауза " + ((wait+19)/20) + " с" : "Перезарядка каждого блока отдельно",
            "Полное восстановление за " + plugin.settings.recharge()/20 + " с"));
    }

    void click(Player p, int slot, long now) {
        if (now < nextClick) return;
        nextClick = now+2;
        var group = choices.get(slot);
        if (group!=null && group.size()==1) {
            plugin.fire(p,station,group.getFirst());
        } else if (group!=null) {
            focus = group;
            page = 0;
            plugin.note(p,"Выбери одну из целей в правом столбце.",AQUA);
        } else {
            switch (slot) {
                case 9 -> { if (Grid.zoom(plugin.settings.radius(),zoom)>16) zoom++; }
                case 18 -> zoom=Math.max(0,zoom-1);
                case 36,50 -> { focus=null; page=0; zoom=0; }
                case 51 -> page=Math.max(0,page-1);
                case 52 -> page=Math.min(pages-1,page+1);
                case 53 -> {
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (p.getOpenInventory().getTopInventory().getHolder(false)==this) p.closeInventory();
                    });
                    return;
                }
                default -> { return; }
            }
        }
        render(plugin.flights.snapshot(plugin.settings.training()),now);
    }
}
