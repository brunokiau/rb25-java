package com.brunomad.rb25.summary;

import java.util.Map;
import java.util.NavigableMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.LongAdder;

import com.brunomad.rb25.gateway.GatewayType;

public class PaymentMetrics {
    private static class Stats {
        final LongAdder count = new LongAdder();
        final LongAdder sumInCents = new LongAdder();
    }

    private final ConcurrentSkipListMap<Long, ConcurrentHashMap<GatewayType, Stats>> metrics = new ConcurrentSkipListMap<>();

    public void recordPayment(long timestamp, int amountInCents, GatewayType type) {
        ConcurrentHashMap<GatewayType, Stats> byGateway = metrics.computeIfAbsent(timestamp, t -> new ConcurrentHashMap<>());
        Stats stats = byGateway.computeIfAbsent(type, g -> new Stats());

        stats.count.increment();
        stats.sumInCents.add(amountInCents);
    }

    public Map<GatewayType, Result> getMetricsInRange(long fromInclusive, long toExclusive) {
        Map<GatewayType, Result> metricsMap = new ConcurrentHashMap<>();

        NavigableMap<Long, ConcurrentHashMap<GatewayType, Stats>> sub =
                metrics.subMap(fromInclusive, true, toExclusive, true);

        for (ConcurrentHashMap<GatewayType, Stats> byGateway : sub.values()) {
            for (Map.Entry<GatewayType, Stats> entry : byGateway.entrySet()) {
                GatewayType gateway = entry.getKey();
                Stats stats = entry.getValue();

                metricsMap.computeIfAbsent(gateway, g -> new Result()).add(stats);
            }
        }

        return metricsMap;
    }

    public static class Result {
        private final LongAdder count = new LongAdder();
        private final LongAdder sumInCents = new LongAdder();

        public void add(Stats stats) {
            count.add(stats.count.sum());
            sumInCents.add(stats.sumInCents.sum());
        }

        public long getTotalRequests() {
            return count.sum();
        }

        public long getTotalAmount() {
            return sumInCents.sum();
        }

        @Override
        public String toString() {
            return "{ totalRequests: " + getTotalRequests() + ", totalAmount: " + getTotalAmount() + " }";
        }
    }
}

