package org.mate.mate10.controller;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.mate.mate10.common.Result;
import org.mate.mate10.dto.MonitorSummaryDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;
import java.util.concurrent.TimeUnit;

@Slf4j
@RestController
@RequestMapping("/api/monitor")
public class MonitorController {

    @Autowired
    private MeterRegistry meterRegistry;

    @PreAuthorize("hasRole('ADMIN')")
    @GetMapping("/summary")
    public Result<MonitorSummaryDTO> summary() {
        return Result.success(buildSummary());
    }

    private MonitorSummaryDTO buildSummary() {
        MonitorSummaryDTO dto = new MonitorSummaryDTO();
        dto.setUptime(buildUptime());
        dto.setCpu(buildCpu());
        dto.setMemory(buildMemory());
        dto.setThreads(buildThreads());
        dto.setDbPool(buildDbPool());
        dto.setGc(buildGc());
        dto.setHttp(buildHttp());
        return dto;
    }
    //运行时长
    private MonitorSummaryDTO.UptimeInfo buildUptime() {
        MonitorSummaryDTO.UptimeInfo info = new MonitorSummaryDTO.UptimeInfo();
        long ms = (long) gaugeSingle("process.uptime");
        info.setMs(ms);
        info.setHuman(humanizeUptime(ms));
        return info;
    }

    //CPU使用率
    private MonitorSummaryDTO.CpuInfo buildCpu() {
        MonitorSummaryDTO.CpuInfo info = new MonitorSummaryDTO.CpuInfo();
        info.setProcess(gaugeSingle("process.cpu.usage"));
        info.setSystem(gaugeSingle("system.cpu.usage"));
        return info;
    }

    //JVM内存
    private MonitorSummaryDTO.MemoryInfo buildMemory() {
        MonitorSummaryDTO.MemoryInfo info = new MonitorSummaryDTO.MemoryInfo();
        double heapUsed = gaugeSum("jvm.memory.used", "area", "heap");
        double heapMax = gaugeMax("jvm.memory.max", "area", "heap");
        info.setHeapUsed(heapUsed);
        info.setHeapMax(heapMax);
        info.setHeapPercent(heapMax > 0 ? round1(heapUsed / heapMax * 100) : 0);
        info.setNonHeapUsed(gaugeSum("jvm.memory.used", "area", "nonheap"));
        return info;
    }

    //JVM线程
    private MonitorSummaryDTO.ThreadStats buildThreads() {
        MonitorSummaryDTO.ThreadStats stats = new MonitorSummaryDTO.ThreadStats();
        stats.setLive((long) gaugeSingle("jvm.threads.live"));
        stats.setPeak((long) gaugeSingle("jvm.threads.peak"));
        stats.setDaemon((long) gaugeSingle("jvm.threads.daemon"));
        return stats;
    }

    //HikariCP数据库连接池
    private MonitorSummaryDTO.DbPoolInfo buildDbPool() {
        MonitorSummaryDTO.DbPoolInfo info = new MonitorSummaryDTO.DbPoolInfo();
        info.setActive((long) gaugeSingle("hikaricp.connections.active"));
        info.setIdle((long) gaugeSingle("hikaricp.connections.idle"));
        info.setPending((long) gaugeSingle("hikaricp.connections.pending"));
        return info;
    }

    //GC概况
    private MonitorSummaryDTO.GcInfo buildGc() {
        MonitorSummaryDTO.GcInfo info = new MonitorSummaryDTO.GcInfo();
        long count = 0;
        double totalMs = 0;
        for (Timer timer : meterRegistry.find("jvm.gc.pause").timers()) {
            count += timer.count();
            totalMs += timer.totalTime(TimeUnit.MILLISECONDS);
        }
        info.setCount(count);
        info.setTotalMs(round1(totalMs));
        return info;
    }

    //HTTP接口概况,[方法 + URI] 聚合请求次数/ 耗时 ,排除监控端点自身和未匹配路由.取请求次数Top10
    private MonitorSummaryDTO.HttpInfo buildHttp() {
        MonitorSummaryDTO.HttpInfo info = new MonitorSummaryDTO.HttpInfo();
        Map<String, MonitorSummaryDTO.HttpUriItem> grouped = new LinkedHashMap<>();
        long totalCount = 0;
        for (Timer timer : meterRegistry.find("http.server.requests").timers()) {
            String uri = timer.getId().getTag("uri");
            String method = timer.getId().getTag("method");
            String status = timer.getId().getTag("status");
            if (uri == null || uri.startsWith("/actuator") || "UNKNOWN".equals(uri)) {
                continue;
            }
            long count = timer.count();
            if (count <= 0) {
                continue;
            }
            totalCount += count;
            // 同一 uri+method 会因不同 status 拆成多个 Timer，需累加
            MonitorSummaryDTO.HttpUriItem item = grouped.computeIfAbsent(method + " " + uri, k -> {
                MonitorSummaryDTO.HttpUriItem i = new MonitorSummaryDTO.HttpUriItem();
                i.setUri(uri);
                i.setMethod(method);
                return i;
            });
            item.setCount(item.getCount() + count);
            item.setTotalMs(item.getTotalMs() + timer.totalTime(TimeUnit.MILLISECONDS));
            item.setMaxMs(Math.max(item.getMaxMs(), timer.max(TimeUnit.MILLISECONDS)));
            if (status != null && status.startsWith("5")) {
                item.setErrorCount(item.getErrorCount() + count);
            }
        }
        List<MonitorSummaryDTO.HttpUriItem> top = new ArrayList<>(grouped.values());
        top.sort(Comparator.comparingLong(MonitorSummaryDTO.HttpUriItem::getCount).reversed());
        if (top.size() > 10) {
            top = new ArrayList<>(top.subList(0, 10));
        }
        for (MonitorSummaryDTO.HttpUriItem item : top) {
            item.setAvgMs(item.getCount() > 0 ? round1(item.getTotalMs() / item.getCount()) : 0);
        }
        info.setTotalCount(totalCount);
        info.setTop(top);
        return info;
    }

    //MeterRegistry 读取辅助
    //读取单个gauge(同名多只取第一个,不存在或NaN返回 MISSING
    private double gaugeSingle(String name, String... tags) {
        Gauge gauge = meterRegistry.find(name).tags(tags).gauge();
        if (gauge == null) {
            return MonitorSummaryDTO.MISSING;
        }
        double v = gauge.value();
        return Double.isNaN(v) ? MonitorSummaryDTO.MISSING : v;
    }

    //读取同名全部gauge 求和,不存在返回MISSING,NaN记0
    private double gaugeSum(String name, String... tags) {
        Collection<Gauge> gauges = meterRegistry.find(name).tags(tags).gauges();
        if (gauges.isEmpty()) {
            return MonitorSummaryDTO.MISSING;
        }
        double sum = 0;
        for (Gauge g : gauges) {
            double v = g.value();
            if (!Double.isNaN(v)) {
                sum += v;
            }
        }
        return sum;
    }

    //读取同名全部gauge 取最大值如 heap 各内存池上线,不存在返回 MISSING
    private double gaugeMax(String name, String... tags) {
        Collection<Gauge> gauges = meterRegistry.find(name).tags(tags).gauges();
        double max = MonitorSummaryDTO.MISSING;
        for (Gauge g : gauges) {
            double v = g.value();
            if (!Double.isNaN(v) && v > max) {
                max = v;
            }
        }
        return max;
    }

    //展示格式化
    private String humanizeUptime(long ms) {
        if (ms <= 0) {
            return "未知";
        }
        long totalMinutes = ms / 60000;
        long days = totalMinutes / 1440;
        long hours = (totalMinutes % 1440) / 60;
        long minutes = totalMinutes % 60;
        if (days > 0) {
            return days + "天" + hours + "小时" + minutes + "分";
        }
        if (hours > 0) {
            return hours + "小时" + minutes + "分";
        }
        return minutes + "分钟";
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
