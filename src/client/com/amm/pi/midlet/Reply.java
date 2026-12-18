package com.amm.pi.midlet;

import com.amm.pi.wire.Response;

/** Callback for {@link Api#call}. Failures are shown by Api unless {@link #failed} handles them. */
abstract class Reply {
    abstract void ok(Response r);

    /** @return true when the failure was handled and no alert should be shown */
    boolean failed(Response r) {
        return false;
    }
}
