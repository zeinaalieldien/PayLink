package com.paylink.paylink.billers.adapter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class BillerAdapterFactoryTest {
    @Test
    void returnsTheAdapterForItsCode() {
        BillerAdapter water = mock(BillerAdapter.class);
        when(water.billerCode()).thenReturn("AQUACO");
        assertSame(water, new BillerAdapterFactory(List.of(water)).forBiller("AQUACO"));
    }

    @Test
    void rejectsAnUnknownCode() {
        BillerAdapterFactory factory = new BillerAdapterFactory(List.of());
        assertThrows(IllegalArgumentException.class, () -> factory.forBiller("GASCO"));
    }
}
