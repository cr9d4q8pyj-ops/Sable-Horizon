package com.vicoleagues.sablehorizon.navigation;

/** Operations are menu-scoped. A displayed token is a revision, never authority to operate. */
public final class DispatchOrder {
    private DispatchOrder() {}
    public static final int START=1, HOLD=2, FIRST=3, AUTO=4, PLATFORM=5, LIMIT=6, BLOCK=7,
            GROUP=8, POLICY=9, OPEN=10;
}
