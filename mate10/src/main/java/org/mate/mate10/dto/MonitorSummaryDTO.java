package org.mate.mate10.dto;

import lombok.Data;

import java.util.List;

@Data
public class MonitorSummaryDTO {
    private UptimeInfo uptime;
    private CpuInfo cpu;
    private MemoryInfo memory;
    private ThreadStats threads;
    private DbPoolInfo dbPool;
    private GcInfo gc;
    private HttpInfo http;

    public static final double MISSING = -1;

    @Data
    public static class UptimeInfo {
        private long ms;
        private String human;
    }

    @Data
    public static class CpuInfo {
        private double process;
        private double system;
    }

    @Data
    public static class MemoryInfo {
        private double heapUsed;
        private double heapMax;
        private double heapPercent;
        private double nonHeapUsed;
    }

    @Data
    public static class ThreadStats {
        private long live;
        private long peak;
        private long daemon;
    }

    @Data
    public static class DbPoolInfo {
        private long active;
        private long idle;
        private long pending;
    }

    @Data
    public static class GcInfo {
        private long count;
        private double totalMs;
    }

    @Data
    public static class HttpInfo {
        private long totalCount;
        private List<HttpUriItem> top;
    }

    @Data
    public static class HttpUriItem {
        private String uri;
        private String method;
        private long count;
        private double avgMs;
        private double maxMs;
        private long errorCount;
        private double totalMs;
    }
}
