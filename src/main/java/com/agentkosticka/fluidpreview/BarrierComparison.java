package com.agentkosticka.fluidpreview;

import java.util.HashSet;
import java.util.Set;

import static com.agentkosticka.fluidpreview.WaterSpread.*;

/** A virtual wall can save one bank and flood the other. Compare both routes from the same survey. */
record BarrierComparison(int keptDry,int diverted,Set<Pos> saved,Set<Pos> unconfirmed,boolean partial) {
    static final BarrierComparison NONE=new BarrierComparison(0,0,Set.of(),Set.of(),false);
    static BarrierComparison between(Result open,Result blocked,Set<Pos> dams) {
        int kept=0,diverted=0;var saved=new HashSet<Pos>();
        if(!open.limited() && !blocked.limited()) {
            for(var e:open.wet().entrySet()) {
                var p=e.getKey();var w=e.getValue();
                if(!w.wasWet() && !dams.contains(p) && !blocked.surface().containsKey(p) && !blocked.frozen().contains(p)) {
                    kept++;
                }
            }
            saved.addAll(open.washouts());saved.removeAll(blocked.washouts());saved.removeAll(dams);
            for(var e:blocked.wet().entrySet()) {
                var p=e.getKey();
                if(!e.getValue().wasWet() && !open.surface().containsKey(p) && !open.frozen().contains(p))diverted++;
            }
        }
        boolean incomplete=open.partial()||blocked.partial()||open==Result.EMPTY||blocked==Result.EMPTY;
        if(incomplete) {
            // An unobserved route might still reach the component. Never use the
            // green safety mark or promise dry ground on a partial comparison.
            saved.clear();saved.addAll(open.washouts());saved.removeAll(blocked.washouts());saved.removeAll(dams);
            return new BarrierComparison(0,0,Set.of(),Set.copyOf(saved),true);
        }
        return new BarrierComparison(kept,diverted,Set.copyOf(saved),Set.of(),false);
    }
}
