package cn.beiming.serverstatus;

import org.junit.jupiter.api.Test;

import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2026-12-13：线路状态要真的量出来，不能靠人工填、也不能拿记录更新时间冒充。
 *
 * 这里用一个本机起的假 MC 服务端跑真实 TCP 握手，验证三件事：
 * 1. 协议号/主机/端口编码正确，能完整读完 Status Response；
 * 2. 解析失败绝不能写成「离线」——DNS 挂、超时、协议不匹配都只是「不知道」；
 * 3. 拿不到的人数不编，缺字段就是缺字段。
 */
class MinecraftStatusProbeTest {

    /** 起一个只回一次 status 的假 MC 服务端，返回监听端口。 */
    private static int fakeServer(String json, boolean respond) throws Exception {
        ServerSocket server = new ServerSocket(0);
        int port = server.getLocalPort();
        CompletableFuture.runAsync(() -> {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(3000);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                for (int i = 0; i < 2; i++) skipPacket(in);
                if (respond) {
                    OutputStream out = socket.getOutputStream();
                    byte[] payload = json.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    byte[] packet = concat(varInt(0), concat(varInt(payload.length), payload));
                    out.write(concat(varInt(packet.length), packet));
                    out.flush();
                } else {
                    Thread.sleep(2500);
                }
            } catch (Exception ignored) {
                // 假服务端只服务一次，异常不影响断言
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

    @Test
    void probeReportsRealPlayersVersionAndMotd() throws Exception {
        String json = "{\"version\":{\"name\":\"Paper 1.20.4\",\"protocol\":765},"
                + "\"players\":{\"online\":7,\"max\":20},\"description\":{\"text\":\"北冥\"}}";
        int port = fakeServer(json, true);

        ProbeResult result = MinecraftStatusProbe.probe("127.0.0.1", port, 3000);

        assertThat(result.status).isEqualTo("AVAILABLE");
        assertThat(result.onlinePlayers).isEqualTo(7);
        assertThat(result.maxPlayers).isEqualTo(20);
        assertThat(result.version).isEqualTo("Paper 1.20.4");
        assertThat(result.motd).contains("北冥");
        assertThat(result.latencyMs).isNotNull().isGreaterThanOrEqualTo(0);
        assertThat(result.failureKind).isNull();
    }

    @Test
    void unknownHostIsUnknownNeverUnavailable() {
        ProbeResult result = MinecraftStatusProbe.probe(
                "v4.mc-99.beiming.invalid", 25565, 1500);

        assertThat(result.status).isEqualTo("UNKNOWN");
        assertThat(result.failureKind).isEqualTo("DNS");
        assertThat(result.onlinePlayers).isZero();
        assertThat(result.latencyMs).isNull();
    }

    @Test
    void connectionRefusedIsUnavailable() throws Exception {
        int port;
        try (ServerSocket probe = new ServerSocket(0)) {
            port = probe.getLocalPort();
        }
        // 端口刚被关掉，连接会被明确拒绝
        ProbeResult result = MinecraftStatusProbe.probe("127.0.0.1", port, 1500);

        assertThat(result.status).isEqualTo("UNAVAILABLE");
        assertThat(result.failureKind).isEqualTo("REFUSED");
        assertThat(result.maxPlayers).isZero();
    }

    @Test
    void serverThatNeverAnswersIsUnknownNotOffline() throws Exception {
        int port = fakeServer("{}", false);

        ProbeResult result = MinecraftStatusProbe.probe("127.0.0.1", port, 800);

        assertThat(result.status).isEqualTo("UNKNOWN");
        assertThat(result.failureKind).isEqualTo("TIMEOUT");
        assertThat(result.onlinePlayers).isZero();
        assertThat(result.latencyMs).isNull();
    }

    @Test
    void incompleteResponseIsDegradedAndNeverFabricatesNumbers() throws Exception {
        int port = fakeServer("{\"description\":{\"text\":\"还在启动\"}}", true);

        ProbeResult result = MinecraftStatusProbe.probe("127.0.0.1", port, 3000);

        assertThat(result.status).isEqualTo("DEGRADED");
        assertThat(result.onlinePlayers).isZero();
        assertThat(result.maxPlayers).isZero();
        assertThat(result.version).isNull();
        assertThat(result.latencyMs).isNotNull();
    }

    @Test
    void parsesHostPortTargetAndFallsBackToDefaultPort() {
        assertThat(MinecraftStatusProbe.parsePort("v4.mc-4.beiming.games", 25565)).isEqualTo(25565);
        assertThat(MinecraftStatusProbe.parsePort("v4.mc-4.beiming.games:25566", 25565)).isEqualTo(25566);
        assertThat(MinecraftStatusProbe.parseHost("v4.mc-4.beiming.games:25566")).isEqualTo("v4.mc-4.beiming.games");
        assertThat(MinecraftStatusProbe.parseHost("  v4.mc-4.beiming.games  ")).isEqualTo("v4.mc-4.beiming.games");
        assertThat(MinecraftStatusProbe.parsePort("bad:notanumber", 25565)).isEqualTo(25565);
    }
}
