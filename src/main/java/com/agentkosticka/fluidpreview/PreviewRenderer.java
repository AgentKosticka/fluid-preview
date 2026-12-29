package com.agentkosticka.fluidpreview;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class PreviewRenderer {
    private PreviewRenderer() {}
    public static boolean active() { return FluidPreview.source!=null && !FluidPreview.result.wet().isEmpty() && FluidPreview.CONFIG.opacity>0; }
    public static void draw(Frustum frustum) {
        var config=FluidPreview.CONFIG;
        int a=config.opacity*255/100;
        var result=FluidPreview.result;
        for (var entry:result.wet().entrySet()) {
            var p=entry.getKey(); var cell=entry.getValue();
            double h=cell.falling()?0.995:cell.amount()/9.0;
            var bounds=new AABB(p.x()+.009,p.y()+.009,p.z()+.009,p.x()+.991,p.y()+h,p.z()+.991);
            if (!frustum.isVisible(bounds)) continue;
            boolean origin=p.equals(FluidPreview.source);
            boolean caution=config.boundaries && result.uncertainEdges().contains(p);
            int rgb=cell.atRisk() && config.washout ? 0xf46353 : 0x369ee2;
            Gizmos.cuboid(bounds,GizmoStyle.fill(color(rgb,a)));
            if (origin || caution || (cell.atRisk() && config.washout)) {
                int outline=origin ? 0xe7fbff : cell.atRisk() && config.washout ? 0xff6d5f : 0xf1ba4d;
                Gizmos.cuboid(bounds.inflate(.001),GizmoStyle.stroke(color(outline,Math.min(255,a*2)),origin?2:1));
            }
            if (caution && (origin || cell.atRisk() && config.washout)) {
                // Keep the source or washout outline; mark uncertainty inside its top face.
                Vec3 corner=new Vec3(p.x()+.13,p.y()+h+.005,p.z()+.13);
                int amber=color(0xf1ba4d,Math.min(255,a*2));
                Gizmos.line(corner,corner.add(.35,0,0),amber,2);
                Gizmos.line(corner,corner.add(0,0,.35),amber,2);
            }
            if (config.directions && cell.from()!=null) {
                var d=cell.from(); Vec3 v=new Vec3(d.x,d.y,d.z).scale(.22);
                Vec3 c=new Vec3(p.x()+.5,p.y()+(cell.falling()?.53:h+.01),p.z()+.5);
                Gizmos.arrow(c.subtract(v),c.add(v),color(0xc0eafb,Math.min(255,a*2)));
            }
        }
        for (var p:FluidPreview.DAMS) {
            var b=new AABB(Terrain.block(p)).deflate(.006);
            if (frustum.isVisible(b)) Gizmos.cuboid(b,GizmoStyle.strokeAndFill(color(0xe4c98f,a*3/2),1.5f,color(0xe4c98f,a/4)));
        }
    }
    private static int color(int rgb,int alpha) { return rgb | (Math.clamp(alpha,0,255)<<24); }
}
