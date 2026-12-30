package com.agentkosticka.fluidpreview;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.LoggerFactory;

final class Settings {
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    boolean sequential=true, compact=false, enabled=true, directions=true, washout=true, boundaries=true, summary=true,
            renewable=true, renewableLava=false, hints=true;
    static final int DEFAULT_RADIUS=16,DEFAULT_DEPTH=72,MAX_RADIUS=32,MAX_DEPTH=128;
    int opacity=40, radius=DEFAULT_RADIUS, depth=DEFAULT_DEPTH;
    int reachVersion=2;
    double hudX=0,hudY=0;
    static Settings load(Path file) {
        if (Files.isRegularFile(file)) try {
            var data=JsonParser.parseString(Files.readString(file));
            var s=JSON.fromJson(data,Settings.class);
            if (s!=null&&data.isJsonObject()) {
                if(!data.getAsJsonObject().has("reachVersion")||s.reachVersion<2) {
                    // Earlier releases capped whole waterfalls at 12 blocks.
                    // Upgrade that version's default and maximum automatically;
                    // retain deliberately smaller non-default limits.
                    if(s.depth==6||s.depth==12)s.depth=DEFAULT_DEPTH;
                    if(s.radius==12)s.radius=DEFAULT_RADIUS;
                    s.reachVersion=2;
                }
                s.opacity=Math.clamp(s.opacity,0,100); s.radius=Math.clamp(s.radius,4,MAX_RADIUS);
                s.depth=Math.clamp(s.depth,1,MAX_DEPTH);
                s.hudX=HudPosition.clamp(s.hudX);s.hudY=HudPosition.clamp(s.hudY);return s;
            }
        } catch (IOException|JsonParseException ignored) {
            LoggerFactory.getLogger("fluid-preview").warn("Could not read {}. Using default settings.",file.getFileName());
        }
        return new Settings();
    }
    void save(Path file) {
        try {
            hudX=HudPosition.clamp(hudX);hudY=HudPosition.clamp(hudY);
            Files.createDirectories(file.getParent());
            Files.writeString(file,JSON.toJson(this)+System.lineSeparator());
        } catch (IOException ex) {
            LoggerFactory.getLogger("fluid-preview").warn("Could not save {}",file.getFileName(),ex);
        }
    }
}
