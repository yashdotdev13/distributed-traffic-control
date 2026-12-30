package com.yashdotdev.distributed_traffic_control.lifecycle;

import com.yashdotdev.distributed_traffic_control.allocation.CapacityAllocator;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CapacityAllocatorShutdownHandlerTest {

    @Test
    void shouldReleaseAllLeasesWhenApplicationContextCloses() {
        CapacityAllocator allocator = mock(CapacityAllocator.class);

        AnnotationConfigApplicationContext context =
                new AnnotationConfigApplicationContext();

        context.getBeanFactory().registerSingleton("capacityAllocator", allocator);
        context.registerBean(CapacityAllocatorShutdownHandler.class);

        context.refresh();
        context.close();

        verify(allocator).releaseAll();
    }

    @Test
    void shouldNotPropagateExceptionWhenLeaseReleaseFails() {
        CapacityAllocator allocator = mock(CapacityAllocator.class);

        doThrow(new IllegalStateException("Simulated Redis failure"))
                .when(allocator).releaseAll();

        AnnotationConfigApplicationContext context =
                new AnnotationConfigApplicationContext();

        context.getBeanFactory().registerSingleton("capacityAllocator", allocator);
        context.registerBean(CapacityAllocatorShutdownHandler.class);

        context.refresh();

        assertDoesNotThrow(context::close);

        verify(allocator).releaseAll();
    }
}

