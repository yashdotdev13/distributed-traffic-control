package com.yashdotdev.distributed_traffic_control.lifecycle;

import com.yashdotdev.distributed_traffic_control.allocation.CapacityAllocator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class CapacityAllocatorShutdownHandler {

    private final CapacityAllocator capacityAllocator;

    @EventListener(ContextClosedEvent.class)
    public void onApplicationShutdown() {
        log.info("Application shutdown detected. Releasing active quota leases.");

        try {
            capacityAllocator.releaseAll();
            log.info("Successfully released active quota leases.");
        }
        catch (RuntimeException exception) {
            log.error("Failed to release all active quota leases during shutdown.", exception);
        }
    }
}
