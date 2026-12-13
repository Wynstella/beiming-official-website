package cn.beiming.serverstatus;

import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2026-12-13：自动探测必须真的改线路状态，而不是只往快照表塞一条记录。
 *
 * 这里锁三件事：
 * 1. 探测成功 → 线路 AVAILABLE，快照带上真实人数和延迟；
 * 2. 探测失败 → 线路停在 UNKNOWN，人数 0、延迟 null，绝不编；
 * 3. 停用的采集源不参与探测（配置状态是人工决定的，机器不许覆盖）。
 *
 * 探测主体是采集源：快照要挂在一个启用中的源上才公开可见，线路按同目标跟着更新。
 */
class ServerStatusProbeFlowTest {

    private static ServerStatusStore store() {
        return new ServerStatusStore(new NoopServerStatusPersistence());
    }

    private static AuthUser admin() {
        return new AuthUser("usr_admin", "admin", java.util.Set.of("ADMIN"), "ACTIVE");
    }

    private static int fakeServer(String json) throws Exception {
        ServerSocket server = new ServerSocket(0);
        int port = server.getLocalPort();
        CompletableFuture.runAsync(() -> {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(3000);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                for (int i = 0; i < 2; i++) skipPacket(in);
                OutputStream out = socket.getOutputStream();
                byte[] payload = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                byte[] packet = concat(varInt(0), concat(varInt(payload.length), payload));
                out.write(concat(varInt(packet.length), packet));
                out.flush();
            } catch (Exception ignored) {
                // 只服务一次
            } finally {
                try { server.close(); } catch (Exception ignored) { }
            }
        });
        return port;
    }

    private static void skipPacket(DataInputStream in) throws Exception {
        int length = readVarInt(in);
        for (int read = 0; read < length; read++) in.readByte();
    }

    private static int readVarInt(DataInputStream in) throws Exception {
        int num = 0, shift = 0;
        while (true) {
            int b = in.readByte() & 0xFF;
            num |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return num;
            shift += 7;
            if (shift > 35) throw new IllegalStateException("varint too big");
        }
    }

    private static byte[] varInt(int value) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        while (true) {
            int b = value & 0x7F;
            value >>>= 7;
            if (value != 0) out.write(b | 0x80); else { out.write(b); return out.toByteArray(); }
        }
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** 源是采集主体，线路是同目标的公开入口，两者成对建。 */
    private static String createSourceAndLine(ServerStatusStore store, String instanceName, String lineName, String target) {
        Map<String, Object> source = store.createSource(null, admin(), Map.of(
                "instanceName", instanceName,
                "instanceKind", "SURVIVAL",
                "sourceType", "MINECRAFT_PING",
                "target", target,
                "reason", "probe test"));
        store.createLine(null, admin(), Map.of(
                "name", lineName,
                "entryAddress", target,
                "checkTarget", target,
                "reason", "probe test"));
        return (String) source.get("sourceId");
    }

    @Test
    void successfulProbeWritesRealNumbersAndFlipsLineToAvailable() throws Exception {
        String json = "{\"version\":{\"name\":\"1.20.4\",\"protocol\":765},"
                + "\"players\":{\"online\":3,\"max\":20},\"description\":\"北冥 \u4e3b\u57df\"}";
        int port = fakeServer(json);
        ServerStatusStore store = store();
        createSourceAndLine(store, "测试实例", "测试线路", "127.0.0.1:" + port);

        Map<String, Object> summary = store.probeAllSources(3000, 200);

        assertThat(summary.get("probed")).isEqualTo(1);
        assertThat(summary.get("succeeded")).isEqualTo(1);

        List<Map<String, Object>> lines = (List<Map<String, Object>>) store.publicLines(Map.of()).get("items");
        Map<String, Object> line = lines.get(0);
        assertThat(line.get("status")).isEqualTo("AVAILABLE");
        assertThat(line.get("latencyMs")).isNotNull();
        assertThat(line.get("lastCheckedAt")).isNotNull();

        List<Map<String, Object>> snapshots = (List<Map<String, Object>>) store.publicSnapshots(Map.of()).get("items");
        assertThat(snapshots).hasSize(1);
        assertThat(snapshots.get(0).get("onlinePlayers")).isEqualTo(3);
        assertThat(snapshots.get(0).get("maxPlayers")).isEqualTo(20);
        assertThat(snapshots.get(0).get("version")).isEqualTo("1.20.4");
        assertThat(snapshots.get(0).get("source")).isEqualTo("SCHEDULED");
    }

    @Test
    void unreachableTargetStaysUnknownAndNeverFabricatesNumbers() {
        ServerStatusStore store = store();
        createSourceAndLine(store, "解不出的实例", "解不出的线路", "v4.mc-99.beiming.invalid");

        Map<String, Object> summary = store.probeAllSources(1500, 200);

        assertThat(summary.get("failed")).isEqualTo(1);
        List<Map<String, Object>> lines = (List<Map<String, Object>>) store.publicLines(Map.of()).get("items");
        Map<String, Object> line = lines.get(0);
        assertThat(line.get("status")).isEqualTo("UNKNOWN");
        assertThat(line.get("latencyMs")).isNull();

        List<Map<String, Object>> snapshots = (List<Map<String, Object>>) store.publicSnapshots(Map.of()).get("items");
        assertThat(snapshots).hasSize(1);
        assertThat(snapshots.get(0).get("onlinePlayers")).isEqualTo(0);
        assertThat(snapshots.get(0).get("maxPlayers")).isEqualTo(0);
        assertThat(snapshots.get(0).get("latencyMs")).isNull();
        assertThat(snapshots.get(0).get("degraded")).isEqualTo(true);
    }

    @Test
    void refusedPortIsUnavailableNotUnknown() throws Exception {
        int port;
        try (ServerSocket probe = new ServerSocket(0)) {
            port = probe.getLocalPort();
        }
        ServerStatusStore store = store();
        createSourceAndLine(store, "关着的实例", "关着的线路", "127.0.0.1:" + port);

        store.probeAllSources(1500, 200);

        List<Map<String, Object>> lines = (List<Map<String, Object>>) store.publicLines(Map.of()).get("items");
        assertThat(lines.get(0).get("status")).isEqualTo("UNAVAILABLE");
    }

    @Test
    void disabledLineIsNotProbed() {
        ServerStatusStore store = store();
        String sourceId = createSourceAndLine(store, "停用实例", "停用线路", "v4.mc-8.beiming.invalid");
        store.disableSource(null, admin(), sourceId, Map.of("reason", "停用"));

        Map<String, Object> summary = store.probeAllSources(1500, 200);

        assertThat(summary.get("probed")).isEqualTo(0);
        assertThat(store.publicSnapshots(Map.of()).get("items")).isEqualTo(List.of());
    }

    /**
     * 2026-12-13：这条是真机上抓到的 bug —— 5 条线路全都 UNKNOWN，overview 却报 ONLINE。
     * 原因是 overallStatus 末行 `return instances.isEmpty() ? "UNKNOWN" : "ONLINE"`：
     * 只要实例列表非空，不管状态是什么都算 ONLINE。等于对访客说「服务器活着」。
     * 一条都没探通的时候，整体必须是 UNKNOWN。
     */
    @Test
    void allUnknownLinesNeverReportOverallOnline() {
        ServerStatusStore store = store();
        for (int i = 1; i <= 3; i++) {
            createSourceAndLine(store, "不可达实例" + i, "不可达线路" + i, "v4.mc-" + i + ".beiming.invalid");
        }

        store.probeAllSources(1200, 200);
        Map<String, Object> overview = store.overview(new TestStatusCollector());

        assertThat(overview.get("overallStatus")).isEqualTo("UNKNOWN");
        assertThat(overview.get("onlinePlayers")).isEqualTo(0);
        assertThat(String.valueOf(overview.get("degradeReasons"))).contains("NO_REACHABLE_TARGET");
    }

    @Test
    void oneReachableTargetMakesOverallAvailable() throws Exception {
        String json = "{\"version\":{\"name\":\"1.20\",\"protocol\":765},"
                + "\"players\":{\"online\":5,\"max\":20},\"description\":\"x\"}";
        int port = fakeServer(json);
        ServerStatusStore store = store();
        createSourceAndLine(store, "可达实例", "可达线路", "127.0.0.1:" + port);
        createSourceAndLine(store, "不可达实例", "不可达线路", "v4.mc-9.beiming.invalid");

        store.probeAllSources(2000, 200);
        Map<String, Object> overview = store.overview(new TestStatusCollector());

        assertThat(overview.get("overallStatus")).isEqualTo("ONLINE");
        assertThat(overview.get("onlinePlayers")).isEqualTo(5);
        assertThat(overview.get("maxPlayers")).isEqualTo(20);
    }

    @Test
    void snapshotsAreTrimmedPerLine() throws Exception {
        String json = "{\"version\":{\"name\":\"1.20\",\"protocol\":765},"
                + "\"players\":{\"online\":1,\"max\":10},\"description\":\"x\"}";
        ServerStatusStore store = store();
        int port = fakeServer(json);
        createSourceAndLine(store, "留存实例", "留存线路", "127.0.0.1:" + port);

        for (int i = 0; i < 3; i++) {
            store.probeAllSources(2000, 2);
        }

        List<Map<String, Object>> snapshots = (List<Map<String, Object>>) store.publicSnapshots(Map.of()).get("items");
        assertThat(snapshots.size()).isLessThanOrEqualTo(2);
    }
}
