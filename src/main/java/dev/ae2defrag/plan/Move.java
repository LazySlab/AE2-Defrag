package dev.ae2defrag.plan;

public record Move<K>(K kind, Disk<K> from, Disk<K> to, long amount) {}
