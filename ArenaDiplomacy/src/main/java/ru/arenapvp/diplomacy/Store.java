package ru.arenapvp.diplomacy;

import com.google.gson.*;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.StandardCopyOption.*;
import static ru.arenapvp.diplomacy.WorldState.*;

/** Main-thread snapshots. Nothing is published until the new file has replaced the old one. */
final class Store {
    private static final Gson JSON=new GsonBuilder().disableHtmlEscaping().create();
    private final Path file;
    private WorldState state;
    private String image;
    Store(Path dir) throws IOException {
        Files.createDirectories(dir);
        file=dir.resolve("countries.json");
        if(Files.notExists(file)) {
            install(new WorldState());
        } else {
            image=Files.readString(file);
            JsonObject root=JsonParser.parseString(image).getAsJsonObject();
            if(!root.has("schema")||root.get("schema").getAsInt()!=1 || !root.has("nations")
                || !root.has("offers") || !root.has("relations")) throw new IOException("Повреждён реестр стран или другая версия данных.");
            state=JSON.fromJson(image,WorldState.class);
            validate(state);
        }
    }
    private static void validate(WorldState s) throws IOException {
        Set<UUID> members=new HashSet<>();
        for(var e:s.nations.entrySet()) {
            Nation n=e.getValue();
            if(!e.getKey().equals(n.id)||n.funds<0||n.tax<0||n.profile==null||!n.citizens.containsKey(n.leader))
                throw new IOException("Проверь данные страны "+e.getKey());
            for(var c:n.citizens.entrySet())
                if(!members.add(c.getKey())||n.leads(c.getKey())!=(c.getValue().role()==Role.LEADER))
                    throw new IOException("Ошибка гражданства "+c.getKey());
        }
    }
    WorldState read() { return state; }
    <T> T change(Function<WorldState,T> action) throws IOException {
        WorldState draft=JSON.fromJson(image,WorldState.class);
        long now=System.currentTimeMillis();
        draft.offers.values().removeIf(o->o.expired(now));
        T result=action.apply(draft);
        install(draft);
        return result;
    }
    private void install(WorldState draft) throws IOException {
        validate(draft);
        String next=JSON.toJson(draft);
        Path tmp=Files.createTempFile(file.getParent(),"country-",".new");
        try {
            try(FileChannel channel=FileChannel.open(tmp,StandardOpenOption.WRITE)) {
                ByteBuffer buf=ByteBuffer.wrap(next.getBytes(UTF_8));
                while(buf.hasRemaining()) channel.write(buf);
                channel.force(true);
            }
            try {Files.move(tmp,file,ATOMIC_MOVE,REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException fallback) {Files.move(tmp,file,REPLACE_EXISTING);}
        } finally {Files.deleteIfExists(tmp);}
        image=next;
        state=draft;
    }
}
