package com.paylink.paylink.billers.adapter;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Factory: returns the adapter for a biller code, so callers never depend on a concrete adapter. */
@Component
public class BillerAdapterFactory {
    private final Map<String, BillerAdapter> adapters;

    public BillerAdapterFactory(List<BillerAdapter> adapters) {
        this.adapters = adapters.stream().collect(Collectors.toMap(BillerAdapter::billerCode, Function.identity()));
    }

    public BillerAdapter forBiller(String billerCode) {
        BillerAdapter adapter = billerCode == null ? null : adapters.get(billerCode);
        if (adapter == null) {
            throw new IllegalArgumentException("Unknown biller code: " + billerCode);
        }
        return adapter;
    }
}
