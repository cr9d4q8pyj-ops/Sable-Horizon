package com.vicoleagues.sablehorizon.server;

/** Implemented by the level mixin to reuse the vanilla block entity tick lifecycle. */
public interface RetainedBlockEntityTicks {
    void horizon$tickIfIdle();
}
