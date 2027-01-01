package com.vicoleagues.sablehorizon.navigation;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** A single server-side working copy, scoped to a physical open menu. */
public interface RailPlan {
    int SELECT=1, APPEND=2, INSERT=3, UP=4, DOWN=5, REMOVE=6, PASS=7, DWELL=8,
            SIGNAL=9, PLATFORM=10, SOURCE=11, BRANCH=12, LIMIT=13, PRIORITY=14, NEXT=15,
            PAGE=16, UNDO=17, APPLY=18, COPY=19, REFRESH=20, CRUISE=21, REINSTATE=22;
    int AUTO=0, MAPPED=1, TAUGHT=2;
    CompoundTag snapshot();
    /** Returns true only after a successful commit. */
    boolean edit(ServerPlayer player,String token,int operation,int value);
}
