package com.carservice.legal;

import java.util.Set;

/** Whoever hands data to somebody else says here to whom, as this server is set up. The legal texts name them then. */
@FunctionalInterface
public interface UsedProcessors {

    Set<Processor> find();
}
