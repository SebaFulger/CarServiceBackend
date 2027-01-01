package com.carservice.storage;

import com.carservice.legal.Processor;
import com.carservice.legal.UsedProcessors;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Files are with the company that has the storage. */
@Component
class StorageProcessor implements UsedProcessors {

    private final StorageProperties settings;

    StorageProcessor(StorageProperties settings) {
        this.settings = settings;
    }

    @Override
    public Set<Processor> find() {
        return settings.isConfigured() ? Set.of(Processor.STORAGE) : Set.of();
    }
}
