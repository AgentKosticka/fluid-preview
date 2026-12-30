package com.agentkosticka.fluidpreview;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.LoggerFactory;

final class Settings {
    private static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    boolean enabled=true, directions=true, washout=true, boundaries=true, summary=true, renewable=true, hints=true;
    int opacity=40, radius=12, depth=6;
    double hudX=0,hudY=0;
    static Settings load(Path file) {
        if (Files.isRegularFile(file)) try {
            var s=JSON.fromJson(Files.readString(file),Settings.class);
            if (s!=null) {
                s.opacity=Math.clamp(s.opacity,0,100); s.radius=Math.clamp(s.radius,4,16);
                s.depth=Math.clamp(s.depth,1,12);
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
