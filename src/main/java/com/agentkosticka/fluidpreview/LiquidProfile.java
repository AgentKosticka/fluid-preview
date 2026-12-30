package com.agentkosticka.fluidpreview;

/** The bounded solver's value-only description of one registered liquid. */
record LiquidProfile(String id,int color,int dropOff,int slope,int tickDelay,
                     boolean renews,boolean hot,boolean approximate) {
    static final LiquidProfile WATER=new LiquidProfile("minecraft:water",0x488eea,1,4,5,true,false,false);
    static final LiquidProfile LAVA_OVERWORLD=new LiquidProfile("minecraft:lava",0xff8a30,2,2,30,false,true,false);
    static final LiquidProfile LAVA_NETHER=new LiquidProfile("minecraft:lava",0xff8a30,1,4,10,false,true,false);
    LiquidProfile {
        if(id==null||id.isEmpty()||dropOff<1||dropOff>7||slope<0||slope>8||tickDelay<1||tickDelay>1200)
            throw new IllegalArgumentException("Invalid liquid profile");
        color&=0xffffff;
    }
    boolean waterLike(){return id.equals(WATER.id);}
    LiquidProfile withRenewal(boolean value){
        return renews==value?this:new LiquidProfile(id,color,dropOff,slope,tickDelay,value,hot,approximate);
    }
}
