package ru.arenapvp.pvo;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MenuViewTest {
    private static MenuView view(boolean hd,int range,long tick,int page,List<MenuView.Contact> dots) {
        return new MenuView("test/",tick,range,512,page,dots,new int[4],0,hd,true);
    }
    private static final MenuView.Contact DRONE=new MenuView.Contact(17,"Шахед-136",false,false,240,-116,97);
    private static final MenuView.Contact ROCKET=new MenuView.Contact(21,"Ракета",true,false,240,-116,187);

    private static Stream<Component> parts(Component c) {
        return Stream.concat(Stream.of(c),c.children().stream().flatMap(MenuViewTest::parts));
    }
    private static long buttons(Component body,String action) {
        return parts(body).filter(c->c.clickEvent()!=null && c.clickEvent().toString().contains("test/"+action)).count();
    }

    @Test void overlapRetainsBothIndividualTargets() {
        for(boolean hd:new boolean[]{false,true}) {
            var v=view(hd,512,0,0,List.of(DRONE,ROCKET));
            Component body=v.body();
            assertTrue(buttons(body,"target/17")>=4);
            assertTrue(buttons(body,"target/21")>=3);
            assertEquals(1,buttons(body,"reset"));
            assertEquals(1,buttons(body,"in"));
            assertEquals(1,buttons(body,"out"));
        }
    }

    @Test void offMapContactsCanStillBeSelectedInTheList() {
        var zoom=view(true,128,100,0,List.of(DRONE));
        assertFalse(zoom.visible(DRONE));
        assertEquals(3,buttons(zoom.body(),"target/17"));
        assertTrue(view(true,512,100,0,List.of(DRONE)).visible(DRONE));
    }

    @Test void pagedListReachesCrowdedTargetsBeyondDrawingLimit() {
        var dots=new ArrayList<MenuView.Contact>();
        for(int i=1;i<=53;i++)dots.add(new MenuView.Contact(i,"Ракета",true,false,0,-500,77));
        assertEquals(14,MenuView.pages(dots.size()));
        var last=view(true,128,1,13,dots).body();
        assertEquals(3,buttons(last,"target/53"));
        assertEquals(1,buttons(last,"back"));
        assertEquals(0,buttons(last,"target/1"));
    }

    @Test void allFortyPhasesFitAndTheSweepLoops() {
        assertEquals(40*17*7,MenuView.TILES.length);
        for(int id:MenuView.TILES)assertTrue(id>=0 && id+MenuView.FIELD<MenuView.SIDE);
        for(int phase=0;phase<40;phase++) {
            var v=view(true,512,phase*3L,0,List.of(DRONE));
            assertEquals(phase,v.phase());
            assertEquals(16,parts(v.body()).filter(c->c.equals(Component.newline())).count());
        }
        assertEquals(0,view(true,512,120,0,List.of()).phase());
    }

    @Test void noPackPathNeedsNoCustomCharacters() {
        var v=view(false,512,9,0,List.of(DRONE,ROCKET));
        assertTrue(parts(v.body()).noneMatch(c->MenuView.ART.equals(c.font())));
        assertTrue(parts(v.body()).filter(c->c instanceof TextComponent)
            .noneMatch(c->((TextComponent)c).content().codePoints().anyMatch(k->k>=0xe000 && k<=0xf8ff)));
        assertEquals(1,buttons(v.body(),"hd"));
    }

    @Test void mapRadiusIncludesBoundaryAndNorthIsUp() {
        var v=view(true,512,0,0,List.of());
        var north=new MenuView.Contact(2,"Ракета",true,false,0,-512,126);
        assertTrue(v.visible(north));
        assertEquals(77,v.x(north));assertEquals(13,v.y(north));
        assertFalse(v.visible(new MenuView.Contact(2,"Ракета",true,false,0,-512.05,126)));
    }
}
