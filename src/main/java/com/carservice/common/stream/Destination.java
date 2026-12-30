package com.carservice.common.stream;

import java.io.IOException;
import java.io.OutputStream;

/** Where an answer goes that is written piece by piece. Asked for only once it is certain that there will be one. */
public interface Destination {
    OutputStream open() throws IOException;
}
