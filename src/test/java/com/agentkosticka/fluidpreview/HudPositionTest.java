package com.agentkosticka.fluidpreview;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class HudPositionTest {
    @TempDir Path temp;

    @Test void defaultsAndEdgesStayWithinScaledSpace() {
        assertEquals(new HudPosition.Point(5,5),HudPosition.placement(0,0,427,240,240,48));
        assertEquals(new HudPosition.Point(182,187),HudPosition.placement(1,1,427,240,240,48));
        assertEquals(new HudPosition.Point(5,5),HudPosition.placement(-5,Double.NaN,427,240,240,48));
        assertEquals(new HudPosition.Point(0,0),HudPosition.placement(.8,.3,100,30,100,30));
    }
    @Test void dragRoundTripsFractionsAndClamps() {
        var pos=HudPosition.dragged(150,80,0,0,427,240,240,48);
        assertEquals(new HudPosition.Point(150,80),HudPosition.placement(pos.x(),pos.y(),427,240,240,48));
        var resized=HudPosition.placement(pos.x(),pos.y(),1000,600,270,80);
        assertTrue(resized.x()>=5 && resized.y()>=5);
        assertTrue(resized.x()+270<=995 && resized.y()+80<=595);
        assertEquals(new HudPosition.Fraction(1,0),HudPosition.dragged(999,-3,0,0,427,240,240,48));
        assertEquals(new HudPosition.Fraction(.7,.4),HudPosition.dragged(0,0,.7,.4,100,50,100,50));
    }
    @Test void persistentReloadUsesFractionsAndOldConfigsStayTopLeft() throws Exception {
        Path file=temp.resolve("fluid-preview.json");
        Files.writeString(file,"{\"opacity\":65}");
        Settings old=Settings.load(file);
        assertEquals(0,old.hudX);assertEquals(0,old.hudY);
        old.hudX=.825;old.hudY=.415;old.save(file);
        Settings restored=Settings.load(file);
        assertEquals(.825,restored.hudX);assertEquals(.415,restored.hudY);assertEquals(65,restored.opacity);
        Files.writeString(file,"{\"hudX\":2.5,\"hudY\":-9}");
        Settings corrected=Settings.load(file);
        assertEquals(1,corrected.hudX);assertEquals(0,corrected.hudY);
    }
}
