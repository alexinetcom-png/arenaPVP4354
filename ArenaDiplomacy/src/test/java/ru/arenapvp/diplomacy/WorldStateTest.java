package ru.arenapvp.diplomacy;

import java.util.UUID;
import java.nio.file.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static ru.arenapvp.diplomacy.WorldState.*;

final class WorldStateTest {
    private final UUID leader=UUID.randomUUID(), other=UUID.randomUUID(), player=UUID.randomUUID();
    private final WorldState w=new WorldState();
    private final Profile profile=Profile.of("Город","Республика","монет","Рубин");
    private UUID a,b;
    @BeforeEach void setup() {
        w.create(leader,"Alpha","Страна А",profile);
        w.create(other,"Beta","Страна Б",profile);
        a=w.own(leader).id;b=w.own(other).id;
    }
    private UUID last() {return w.offers.keySet().iterator().next();}
    private void agreement(Kind kind) {
        w.propose(leader,b,kind,"Условия",1000);
        w.decide(other,last(),true,false,1);
    }
    private void citizen() {
        w.citizenship(leader,a,player,"Citizen",true,1000);
        w.decide(player,last(),true,false,1);
    }
    @Test void noDuplicateCitizenshipOrNames() {
        assertThrows(Denied.class,()->w.create(leader,"Alpha","Другая",profile));
        assertThrows(Denied.class,()->w.create(player,"Citizen"," страна  а ",profile));
        assertThrows(Denied.class,()->w.create(player,"Citizen","Тест\nВторая",profile));
        assertEquals(2,w.nations.size());
    }
    @Test void applicationCanOnlyBeAcceptedByCorrectCountry() {
        w.citizenship(player,a,player,"Citizen",false,1000);
        UUID id=last();
        assertThrows(Denied.class,()->w.decide(other,id,true,false,1));
        assertThrows(Denied.class,()->w.decide(player,id,true,false,1));
        w.decide(leader,id,true,false,1);
        assertEquals(a,w.own(player).id);
        assertThrows(Denied.class,()->w.decide(leader,id,true,false,1));
    }
    @Test void inviteExpiresAndCanBeWithdrawn() {
        w.citizenship(leader,a,player,"Citizen",true,1000);
        assertThrows(Denied.class,()->w.decide(player,last(),true,false,1000));
        w.decide(leader,last(),false,true,5);
        assertNull(w.of(player));
        assertTrue(w.offers.isEmpty());
    }
    @Test void joiningOneCountryCancelsOtherInvites() {
        w.citizenship(leader,a,player,"Citizen",true,1000);
        w.citizenship(other,b,player,"Citizen",true,1000);
        w.decide(player,last(),true,false,2);
        assertEquals(a,w.own(player).id);
        assertTrue(w.offers.isEmpty());
    }
    @Test void cannotBypassPactOrSignBothSides() {
        w.propose(leader,b,Kind.PACT,"",1000);
        assertThrows(Denied.class,()->w.decide(leader,last(),true,false,1));
        assertThrows(Denied.class,()->w.propose(other,a,Kind.PACT,"",1000));
        w.decide(other,last(),true,false,1);
        assertThrows(Denied.class,()->w.unilateral(leader,b,Status.NEUTRAL,Status.WAR));
        assertThrows(Denied.class,()->w.unilateral(other,a,Status.PACT,Status.WAR));
        agreement(Kind.ALLIANCE);
        assertEquals(Status.ALLIANCE,w.relation(b,a).status());
        w.unilateral(other,a,Status.ALLIANCE,Status.NEUTRAL);
        assertEquals(Status.NEUTRAL,w.relation(a,b).status());
    }
    @Test void trucePeaceAndCancelledOffers() {
        w.propose(leader,b,Kind.PACT,"",1000);
        UUID old=last();
        w.unilateral(leader,b,Status.NEUTRAL,Status.WAR);
        assertThrows(Denied.class,()->w.decide(other,old,true,false,1));
        assertThrows(Denied.class,()->w.propose(leader,b,Kind.ALLIANCE,"",1000));
        agreement(Kind.TRUCE);
        assertEquals(Status.TRUCE,w.relation(a,b).status());
        agreement(Kind.PEACE);
        assertEquals(new Treaty(Status.NEUTRAL,"Условия"),w.relation(b,a));
    }
    @Test void ambassadorsMayProposeButNotDeclareWarOrSign() {
        citizen();
        assertThrows(Denied.class,()->w.propose(player,b,Kind.PACT,"",1000));
        agreement(Kind.EMBASSY);
        w.embassy(leader,a,b,player);
        w.propose(player,b,Kind.PACT,"",1000);
        assertThrows(Denied.class,()->w.unilateral(player,b,Status.NEUTRAL,Status.WAR));
        w.unilateral(other,a,Status.NEUTRAL,Status.WAR);
        assertTrue(w.nation(a).delegates.isEmpty());
        assertTrue(w.nation(a).embassies.isEmpty());
        w.propose(other,a,Kind.PEACE,"",1000);
        assertThrows(Denied.class,()->w.decide(player,last(),true,false,1));
    }
    @Test void leadershipTransfersExplicitly() {
        citizen();
        assertThrows(Denied.class,()->w.leave(leader,leader));
        assertThrows(Denied.class,()->w.appoint(player,player,Role.LEADER));
        w.appoint(leader,player,Role.LEADER);
        assertTrue(w.nation(a).leads(player));
        assertThrows(Denied.class,()->w.appoint(leader,leader,Role.LEADER));
        w.leave(player,leader);
        assertNull(w.of(leader));
    }
    @Test void rejectedOperationNeverChangesDisk(@TempDir Path dir) throws Exception {
        Store db=new Store(dir);
        db.change(s->s.create(leader,"Alpha","Гроссия",profile));
        assertThrows(Denied.class,()->db.change(s->{
            s.nations.clear();throw new Denied("cancel");
        }));
        assertEquals("Гроссия",db.read().own(leader).name);
        assertEquals("Гроссия",new Store(dir).read().own(leader).name);
    }
    @Test void corruptedFileIsPreserved(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("countries.json"),"{}");
        assertThrows(java.io.IOException.class,()->new Store(dir));
        assertEquals("{}",Files.readString(dir.resolve("countries.json")));
    }
}
