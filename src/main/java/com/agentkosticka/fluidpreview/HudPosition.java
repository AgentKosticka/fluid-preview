package com.agentkosticka.fluidpreview;

/** Fractional placement keeps the panel within the current scaled GUI, not physical pixels. */
final class HudPosition {
    static final int MARGIN=5;
    record Point(int x,int y) {}
    record Fraction(double x,double y) {}
    private HudPosition() {}

    static double clamp(double value) {
        return Double.isFinite(value)?Math.clamp(value,0,1):0;
    }
    private static int margin(int screen,int panel) {
        return Math.max(0,Math.min(MARGIN,(screen-panel)/2));
    }
    private static int travel(int screen,int panel,int margin) {
        return Math.max(0,screen-panel-2*margin);
    }
    private static int axis(double fraction,int screen,int panel) {
        int margin=margin(screen,panel);
        return margin+(int)Math.round(clamp(fraction)*travel(screen,panel,margin));
    }
    private static double fraction(double point,double previous,int screen,int panel) {
        int margin=margin(screen,panel),travel=travel(screen,panel,margin);
        return travel==0?clamp(previous):clamp((point-margin)/travel);
    }
    static Point placement(double x,double y,int guiWidth,int guiHeight,int width,int height) {
        return new Point(axis(x,guiWidth,width),axis(y,guiHeight,height));
    }
    static Fraction dragged(double x,double y,double previousX,double previousY,int guiWidth,int guiHeight,int width,int height) {
        return new Fraction(fraction(x,previousX,guiWidth,width),fraction(y,previousY,guiHeight,height));
    }
}
