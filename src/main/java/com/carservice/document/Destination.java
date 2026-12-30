package com.carservice.document;

import java.io.IOException;
import java.io.OutputStream;

/** Where an answer goes that is written piece by piece. Asked for only once it is certain that there will be one. */
interface Destination {
    OutputStream open() throws IOException;
}
