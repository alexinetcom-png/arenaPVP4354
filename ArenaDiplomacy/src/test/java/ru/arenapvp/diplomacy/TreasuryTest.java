package ru.arenapvp.diplomacy;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static ru.arenapvp.diplomacy.WorldState.*;
import static ru.arenapvp.diplomacy.Treasury.*;

final class TreasuryTest {
    @TempDir Path path;
    final UUID player=UUID.randomUUID(), other=UUID.randomUUID();
    private Store store;
    private static class Wallet implements Economy {
        BigDecimal value=new BigDecimal("1000.00");
        @Override public BigDecimal balance(UUID account) throws IOException {return value;}
        @Override public void set(UUID account,BigDecimal next) throws IOException {value=next;}
    }
    private final Wallet wallet=new Wallet();
    private Treasury bank;
    @BeforeEach void setup() throws Exception {
        store=new Store(path);
        Profile profile=Profile.of("","Монархия","крон","Золото");
        store.change(s->s.create(player,"Pilot","Альфа",profile));
        store.change(s->s.create(other,"PilotTwo","Бета",profile));
        bank=new Treasury(store,wallet);
    }
    @Test void moneyUsesCentsAndRejectsBadForms() {
        assertEquals(1234,amount("12,34",15,false));
        assertEquals(1200,amount("12",15,false));
        for(String bad:new String[]{"","1e3","0","0.001","-1","1.4.0","NaN","9999999999999999999","15.01"})
            assertThrows(Denied.class,()->amount(bad,15,false));
    }
    @Test void exactRoundTripSurvivesRestart() throws Exception {
        bank.pay(player,player,Flow.DEPOSIT,17525);
        assertEquals(new BigDecimal("824.75"),wallet.value);
        bank.pay(player,player,Flow.PAYOUT,2525);
        assertEquals(new BigDecimal("850.00"),wallet.value);
        Store reopened=new Store(path);
        assertEquals(15000,reopened.read().own(player).funds);
        assertEquals(2,reopened.read().own(player).ledger.size());
        assertNull(reopened.read().pending);
    }
    @Test void noDebtNoUnauthorizedChargeOrWithdrawal() {
        assertThrows(Denied.class,()->bank.pay(player,player,Flow.DEPOSIT,100001));
        assertThrows(Denied.class,()->bank.pay(player,other,Flow.DEPOSIT,100));
        assertThrows(Denied.class,()->bank.pay(player,player,Flow.PAYOUT,1));
        assertThrows(Denied.class,()->bank.pay(player,player,Flow.PAYOUT,-1));
        assertNull(store.read().pending);
    }
    @Test void voluntaryTaxOnlyOncePerDay() throws Exception {
        store.change(s->s.own(player).tax=1234L);
        assertThrows(Denied.class,()->bank.pay(player,player,Flow.TAX,1));
        bank.pay(player,player,Flow.TAX,1234);
        assertThrows(Denied.class,()->bank.pay(player,player,Flow.TAX,1234));
        assertEquals(1234,store.read().own(player).funds);
    }
    @Test void refusedWriteDoesNotCreditTreasury() {
        var denied=new Wallet(){@Override public void set(UUID id,BigDecimal next) {}};
        assertThrows(Denied.class,()->new Treasury(store,denied).pay(player,player,Flow.DEPOSIT,50));
        assertEquals(0,store.read().own(player).funds);
        assertNull(store.read().pending);
    }
    @Test void interruptionBlocksRetryUntilManualResolution() throws Exception {
        var interrupted=new Wallet(){
            @Override public BigDecimal balance(UUID id) throws IOException {
                if(value.compareTo(BigDecimal.valueOf(1000))!=0) throw new IOException("lost connection");
                return value;
            }
        };
        assertThrows(IOException.class,()->new Treasury(store,interrupted).pay(player,player,Flow.DEPOSIT,123));
        Store reopened=new Store(path);
        UUID id=reopened.read().pending.id();
        assertThrows(Denied.class,()->new Treasury(reopened,interrupted).pay(player,player,Flow.DEPOSIT,123));
        assertEquals(new BigDecimal("998.77"),interrupted.value);
        assertThrows(Denied.class,()->resolve(reopened,UUID.randomUUID(),true));
        resolve(reopened,id,true);
        assertThrows(Denied.class,()->resolve(reopened,id,true));
        assertEquals(123,reopened.read().own(player).funds);
    }
    @Test void bilateralTransfersAndSanctions() throws Exception {
        bank.pay(player,player,Flow.DEPOSIT,2000);
        UUID a=store.read().own(player).id,b=store.read().own(other).id;
        store.change(s->aid(s,player,b,1500));
        assertEquals(500,store.read().own(player).funds);
        assertEquals(1500,store.read().own(other).funds);
        store.change(s->s.sanction(player,b,true));
        assertThrows(Denied.class,()->store.change(s->aid(s,other,a,100)));
        assertThrows(Denied.class,()->store.change(s->aid(s,player,b,10)));
        store.change(s->s.sanction(player,b,false));
        store.change(s->s.unilateral(other,a,Status.NEUTRAL,Status.WAR));
        assertThrows(Denied.class,()->store.change(s->aid(s,player,b,10)));
        assertEquals(500,store.read().own(player).funds);
    }
}
