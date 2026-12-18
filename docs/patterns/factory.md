# Factory (simple factory / registry)

## Problem
Four Spring beans implement BillerAdapter, so injecting a single BillerAdapter is ambiguous. Callers need to choose one by biller code.

## What it is and is not
BillerAdapterFactory looks up an existing bean by code. Spring creates the objects. It is **not** the GoF Factory Method or Abstract Factory; say so if asked in the discussion.

## Classes and interaction
Spring passes every BillerAdapter to the constructor. The factory indexes them by billerCode(). A caller calls forBiller("AQUACO"); an unknown code raises IllegalArgumentException. A duplicate code fails at startup. **No production code calls it yet.**

## Code before
There was no selection code at all: the package had four implementations and a README suggesting "a registry/map".

## AI prompt and answer
The review reported the missing factory; the fix request produced the class. See [the prompt log](../prompt-log.md).

## Critique
A new adapter bean is picked up without editing the factory. Codes are plain strings, so a typo is found only at run time. A switch statement would have needed editing for each biller.

## Final code
```java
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
```
