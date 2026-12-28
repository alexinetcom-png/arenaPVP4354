package ru.arenapvp.pvo;

import java.util.List;
import java.awt.image.BufferedImage;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScreenTest {
    @Test void allFacesAndAllTilesHaveTheSameWorldAndPixelCoordinates() {
        var eye=new Vector(-3.17,64.62,5.25);
        int facing=2;
        for(var dir:new int[][]{{0,1},{0,-1},{1,0},{-1,0}}) {
            var p=Panel.at(eye.getX(),eye.getY(),eye.getZ(),dir[0],dir[1],0);
            assertEquals(facing++,p.facing());
            assertEquals(new Panel.Pixel(384,256),p.aim(eye,p.center().subtract(eye)));
            for(int i=0;i<24;i++) {
                var v=p.frame(i).add(new Vector(dir[0],0,dir[1]).multiply(.5-Panel.OFFSET));
                var pixel=p.aim(eye,v.subtract(eye).normalize());
                assertNotNull(pixel);
                assertEquals(i%6*128+64,pixel.x(),1);
                assertEquals(i/6*128+64,pixel.y(),1);
            }
            assertNull(p.aim(eye,new Vector(-dir[0],0,-dir[1])));
        }
    }

    private Scope scene(int radius) {
        var contacts=List.of(new Scope.Contact(17,"Шахед-136",false,false,240,-116,97,List.of()),
            new Scope.Contact(21,"Ракета",true,false,240,-116,187,List.of()));
        return new Scope(15,radius,512,0,0,0,contacts,new int[4],0,new byte[96*96],0,0);
    }
    @Test void contactsAreClickableOnMapAndIndividuallyInListWhenOverlapping() {
        var s=scene(512);
        assertEquals(17,s.hit(new Panel.Pixel(s.x(240),s.y(-116))));
        assertEquals(17,s.hit(new Panel.Pixel(525,102)));
        assertEquals(21,s.hit(new Panel.Pixel(525,161)));
        assertEquals(0,s.hit(new Panel.Pixel(20,25)));
        assertEquals(Scope.IN,s.hit(new Panel.Pixel(422,485)));
        assertEquals(Scope.OUT,s.hit(new Panel.Pixel(52,485)));
        assertEquals(Scope.CLOSE,s.hit(new Panel.Pixel(736,38)));
        var zoom=scene(128);
        assertFalse(zoom.visible(zoom.contacts().getFirst()));
        assertEquals(17,zoom.hit(new Panel.Pixel(540,93)));
    }

    @Test void onlyChangedMapRectanglesGetSent() {
        var diff=new ScreenPixels();
        var img=new BufferedImage(Panel.W,Panel.H,BufferedImage.TYPE_INT_RGB);
        var all=diff.diff(img);
        assertEquals(24,all.size());
        for(var part:all) assertEquals(16384,part.colors().length);
        assertTrue(diff.diff(img).isEmpty());
        img.setRGB(132,389,0xffffff);
        var patch=diff.diff(img);
        assertEquals(1,patch.size());
        assertEquals(19,patch.getFirst().tile());
        assertEquals(4,patch.getFirst().left());
        assertEquals(5,patch.getFirst().top());
        assertEquals(1,patch.getFirst().colors().length);
    }

    @Test void chartIsStableAndUsesTheMinecraftPalette() {
        var chart=new Plotter();
        Scope scope=scene(512);
        assertEquals(24,chart.paint(scope).size());
        assertTrue(chart.paint(scope).isEmpty());
        var image=chart.preview();
        assertNotEquals(image.getRGB(0,0),image.getRGB(Scope.CX,Scope.CY));
        assertEquals(0xfffcf5,image.getRGB(Scope.CX,Scope.CY) & 0xffffff);
    }
}
