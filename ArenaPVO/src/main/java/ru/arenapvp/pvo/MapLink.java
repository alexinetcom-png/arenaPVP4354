package ru.arenapvp.pvo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;

/** Paper 26.3, Mojang mappings. Private glow frames and maps are client-only.
 * No global map allocation, no saved map files and no real or clickable server entities.
 * Map ids are reused for every panel on each separate connection. */
final class MapLink {
    private static final String GAME="net.minecraft.network.protocol.game.Clientbound";
    private static final String MAP="net.minecraft.world.level.saveddata.maps.";
    private static final String ENTITY="net.minecraft.world.entity.";
    private static final String SYNC="net.minecraft.network.syncher.";
    private static final int FIRST_ENTITY=1_870_435_400;
    private static final int FIRST_MAP=1_870_435_400;
    private final Constructor<?> spawn,patch,update,data,bundle;
    private final Method handle,send;
    private final Field connection;
    private final Object frameType,zero,remove;
    private final Object[] maps=new Object[Panel.TILES], metadata=new Object[Panel.TILES];

    private static Object field(Class<?> type,String field) throws ReflectiveOperationException {
        Field f=type.getDeclaredField(field);
        f.setAccessible(true);
        return f.get(null);
    }

    MapLink() throws ReflectiveOperationException {
        handle=Class.forName("org.bukkit.craftbukkit.entity.CraftEntity").getMethod("getHandle");
        connection=Class.forName("net.minecraft.server.level.ServerPlayer").getField("connection");
        send=connection.getType().getMethod("send",Class.forName("net.minecraft.network.protocol.Packet"));
        Class<?> type=Class.forName(ENTITY+"EntityType");
        Class<?> vec=Class.forName("net.minecraft.world.phys.Vec3");
        Class<?> map=Class.forName(MAP+"MapId");
        Class<?> area=Class.forName(MAP+"MapItemSavedData$MapPatch");
        Class<?> stack=Class.forName("net.minecraft.world.item.ItemStack");
        Class<?> fieldType=Class.forName("net.minecraft.core.component.DataComponentType");
        Class<?> accessor=Class.forName(SYNC+"EntityDataAccessor");
        Class<?> value=Class.forName(SYNC+"SynchedEntityData$DataValue");
        Method create=value.getMethod("create",accessor,Object.class);
        Object flags=field(Class.forName(ENTITY+"Entity"),"DATA_SHARED_FLAGS_ID");
        Object item=field(Class.forName(ENTITY+"decoration.ItemFrame"),"DATA_ITEM");
        Object filled=field(Class.forName("net.minecraft.world.item.Items"),"FILLED_MAP");
        Object mapId=field(Class.forName("net.minecraft.core.component.DataComponents"),"MAP_ID");
        Method set=stack.getMethod("set",fieldType,Object.class);
        Constructor<?> newStack=stack.getConstructor(Class.forName("net.minecraft.world.level.ItemLike"));
        frameType=field(Class.forName(ENTITY+"EntityTypes"),"GLOW_ITEM_FRAME");
        zero=field(vec,"ZERO");
        spawn=Class.forName(GAME+"AddEntityPacket").getConstructor(int.class,UUID.class,double.class,
            double.class,double.class,float.class,float.class,type,int.class,vec,double.class);
        data=Class.forName(GAME+"SetEntityDataPacket").getConstructor(int.class,List.class);
        patch=area.getConstructor(int.class,int.class,int.class,int.class,byte[].class);
        update=Class.forName(GAME+"MapItemDataPacket").getConstructor(map,byte.class,boolean.class,Collection.class,area);
        bundle=Class.forName(GAME+"BundlePacket").getConstructor(Iterable.class);
        int[] ids=new int[Panel.TILES];
        for (int i=0;i<ids.length;i++) {
            ids[i]=FIRST_ENTITY+i;
            maps[i]=map.getConstructor(int.class).newInstance(FIRST_MAP+i);
            Object paper=newStack.newInstance(filled);
            set.invoke(paper,mapId,maps[i]);
            metadata[i]=data.newInstance(ids[i],List.of(
                create.invoke(null,flags,(byte)0x20),create.invoke(null,item,paper)));
        }
        remove=Class.forName(GAME+"RemoveEntitiesPacket").getConstructor(int[].class).newInstance((Object)ids);
    }

    static boolean owns(int id) { return id>=FIRST_ENTITY && id<FIRST_ENTITY+Panel.TILES; }

    void show(Player p, Panel board, List<ScreenPixels.Patch> changes, boolean initial) throws ReflectiveOperationException {
        if (changes.isEmpty()) return;
        List<Object> out=new ArrayList<>(changes.size()+(initial?2*Panel.TILES:0));
        for (ScreenPixels.Patch a:changes) {
            Object rect=patch.newInstance(a.left(),a.top(),a.width(),a.height(),a.colors());
            out.add(update.newInstance(maps[a.tile()],(byte)0,true,null,rect));
        }
        if (initial) for (int i=0;i<Panel.TILES;i++) {
            var v=board.frame(i);
            out.add(spawn.newInstance(FIRST_ENTITY+i,UUID.randomUUID(),v.getX(),v.getY(),v.getZ(),
                0f,0f,frameType,board.facing(),zero,0d));
            out.add(metadata[i]);
        }
        send.invoke(connection.get(handle.invoke(p)),bundle.newInstance(out));
    }

    void hide(Player p) throws ReflectiveOperationException {
        send.invoke(connection.get(handle.invoke(p)),remove);
    }
}
