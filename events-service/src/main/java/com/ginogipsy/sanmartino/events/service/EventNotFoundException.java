package com.ginogipsy.sanmartino.events.service;

import java.io.Serial;
import java.util.UUID;

public class EventNotFoundException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public EventNotFoundException(UUID id) {
        super("Event not found: " + id);
    }
}
