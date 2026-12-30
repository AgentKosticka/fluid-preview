package com.agentkosticka.fluidpreview;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class PlanHistory<K,V> {
    private final LinkedHashMap<K,V> plan=new LinkedHashMap<>();
    private final ArrayDeque<Map<K,V>> past=new ArrayDeque<>(),future=new ArrayDeque<>();

    Map<K,V> view(){return java.util.Collections.unmodifiableMap(plan);}

    private void checkpoint(){
        if(past.size()==64)past.removeFirst();
        past.addLast(new LinkedHashMap<>(plan));
        future.clear();
    }
    void add(K key,V value){checkpoint();plan.put(key,value);}
    void remove(K key){if(plan.containsKey(key)){checkpoint();plan.remove(key);}}
    void clear(){if(!plan.isEmpty()){checkpoint();plan.clear();}}
    void reset(){plan.clear();past.clear();future.clear();}

    boolean applyDraft(List<K> order){
        var next=new LinkedHashMap<K,V>();
        for(var key:order)next.put(key,plan.get(key));
        if(next.size()!=order.size()||!plan.keySet().containsAll(next.keySet())||
                order.equals(new ArrayList<>(plan.keySet())))return false;
        checkpoint();
        plan.clear();
        plan.putAll(next);
        return true;
    }
    boolean step(boolean redo){
        var from=redo?future:past;
        if(from.isEmpty())return false;
        (redo?past:future).addLast(new LinkedHashMap<>(plan));
        plan.clear();
        plan.putAll(from.removeLast());
        return true;
    }
}
