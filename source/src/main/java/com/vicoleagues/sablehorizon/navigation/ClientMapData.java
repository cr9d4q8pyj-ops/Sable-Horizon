package com.vicoleagues.sablehorizon.navigation;

import net.minecraft.nbt.CompoundTag;

/** Contains no client game classes, keeping network registration safe on dedicated servers. */
public final class ClientMapData {
    public static CompoundTag snapshot=new CompoundTag();
    public static void accept(CompoundTag data){snapshot=data;}
    public static void clear(){snapshot=new CompoundTag();}
    private ClientMapData() {}
}
