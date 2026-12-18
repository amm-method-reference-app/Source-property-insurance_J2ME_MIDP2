package com.amm.pi.midlet;

import com.amm.pi.wire.Request;
import com.amm.pi.wire.Response;

/** Called when a form's request succeeded on the server. */
interface FormDone {
    void done(FormScreen form, Request sent, Response reply);
}
