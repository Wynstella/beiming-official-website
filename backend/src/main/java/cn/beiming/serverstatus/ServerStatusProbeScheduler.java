package cn.beiming.serverstatus;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时给线路做真实探测。
 *
 * 2026-12-13：官网状态页「地址已公布 · 实时状态待采集」那行字，根子在这里——
 * 一条线路都没被真正问过。这个调度器每隔一段时间按 MC 协议问一遍，
 * 结果落快照、回写线路状态。
 *
 * 默认关闭，由 `server-status.probe.enabled` 显式打开：测试环境不该跑真网络。
 */
@Component
@ConditionalOnProperty(name = "server-status.probe.enabled", havingValue = "true")
class ServerStatusProbeScheduler {

    private static final Logger log = LoggerFactory.getLogger(ServerStatusProbeScheduler.class);

    private final ServerStatusStore store;
    private final int timeoutMs;
    private final int retentionPerLine;

    ServerStatusProbeScheduler(ServerStatusStore store,
                               @Value("${server-status.probe.timeout-ms:3000}") int timeoutMs,
                               @Value("${server-status.probe.retention-per-line:200}") int retentionPerLine) {
        this.store = store;
        this.timeoutMs = timeoutMs;
        this.retentionPerLine = retentionPerLine;
    }

    @Scheduled(
            initialDelayString = "${server-status.probe.initial-delay-ms:20000}",
            fixedDelayString = "${server-status.probe.interval-ms:60000}")
    void probeRound() {
        try {
            java.util.Map<String, Object> summary = store.probeAllSources(timeoutMs, retentionPerLine);
            Object probed = summary.get("probed");
            if (probed instanceof Integer count && count > 0) {
                log.info("server-status probe round: probed={} succeeded={} failed={}",
                        probed, summary.get("succeeded"), summary.get("failed"));
            }
        } catch (RuntimeException exception) {
            // 一轮探测炸掉不该拖垮整个进程，记日志等下一轮
            log.warn("server-status probe round failed: {}", exception.toString());
        }
    }
}
