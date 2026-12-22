package com.selassies.table.service;

import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/** Serializes table and reservation changes from the first check through the last write. */
@Component
public class BookingWriteCoordinator {
    public synchronized <T> T write(Supplier<T> operation) {
        return operation.get();
    }

    public synchronized void write(Runnable operation) {
        operation.run();
    }
}
