package com.vicoleagues.sablehorizon.compat;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;

/** Implemented only by inspected Simurail auxiliary bodies, never by all bodies. */
public interface OwnedPhysicsBody {
    ServerSubLevel horizon$getParent();
}
