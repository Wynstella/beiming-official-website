package cn.beiming.serverstatus;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.PortUnreachableException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;

/**
 * Minecraft Server List Ping（1.7+ 协议）的纯 JDK 实现。
 *
 * 2026-12-13：官网线路状态此前只能靠人工填，或拿记录更新时间冒充「最近检查」。
 * 这里直接用标准协议问服务器本人：多少人、多少上限、什么版本、MOTD 是什么、往返多少毫秒。
 *
 * 最要紧的一条设计：**拿不到 ≠ 离线**。域名解析失败、连接超时、协议不匹配都只说明
 * 「我们不知道」，必须落 UNKNOWN；只有 TCP 被明确拒绝（RST）才是 UNAVAILABLE。
 * 任何失败都不得编造人数或延迟。
 */
final class MinecraftStatusProbe {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 1.19.1 起的协议号，仅用于握手协商，服务端按自己的版本回 Status。 */
    private static final int HANDSHAKE_PROTOCOL = 760;

    private MinecraftStatusProbe() {
    }

    static ProbeResult probe(String host, int port, int timeoutMs) {
        if (host == null || host.isBlank()) {
            return ProbeResult.failure("UNKNOWN", "MISSING_TARGET");
        }
        int effectiveTimeout = Math.max(200, timeoutMs);
        Socket socket = new Socket();
        long startedAt = System.nanoTime();
        try {
            socket.connect(new InetSocketAddress(host, port), effectiveTimeout);
            socket.setSoTimeout(effectiveTimeout);

            byte[] hostBytes = host.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream handshake = new ByteArrayOutputStream();
            writeVarInt(handshake, 0);
            writeVarInt(handshake, HANDSHAKE_PROTOCOL);
            writeVarInt(handshake, hostBytes.length);
            handshake.write(hostBytes);
            handshake.write((port >> 8) & 0xFF);
            handshake.write(port & 0xFF);
            writeVarInt(handshake, 1);

            OutputStream out = socket.getOutputStream();
            writeVarInt(out, handshake.size());
            out.write(handshake.toByteArray());
            writeVarInt(out, 1);
            writeVarInt(out, 0);
            out.flush();

            DataInputStream in = new DataInputStream(socket.getInputStream());
            int packetLength = readVarInt(in);
            if (packetLength <= 0 || packetLength > 1 << 21) {
                return ProbeResult.failure("UNKNOWN", "PROTOCOL");
            }
            int packetId = readVarInt(in);
            if (packetId != 0) {
                return ProbeResult.failure("UNKNOWN", "PROTOCOL");
            }
            int jsonLength = readVarInt(in);
            if (jsonLength <= 0 || jsonLength > 1 << 21 || jsonLength > packetLength) {
                return ProbeResult.failure("UNKNOWN", "PROTOCOL");
            }
            byte[] buffer = new byte[jsonLength];
            in.readFully(buffer);

            int latencyMs = (int) Math.max(0, (System.nanoTime() - startedAt) / 1_000_000L);
            return parseStatus(new String(buffer, StandardCharsets.UTF_8), latencyMs);
        } catch (UnknownHostException e) {
            return ProbeResult.failure("UNKNOWN", "DNS");
        } catch (SocketTimeoutException e) {
            return ProbeResult.failure("UNKNOWN", "TIMEOUT");
        } catch (ConnectException | NoRouteToHostException | PortUnreachableException e) {
            return ProbeResult.failure("UNAVAILABLE", "REFUSED");
        } catch (EOFException e) {
            return ProbeResult.failure("UNKNOWN", "PROTOCOL");
        } catch (IOException e) {
            return ProbeResult.failure("UNKNOWN", "IO");
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 关闭失败不影响结果
            }
        }
    }

    private static ProbeResult parseStatus(String json, int latencyMs) {
        JsonNode root;
        try {
            root = MAPPER.readTree(json);
        } catch (Exception e) {
            return ProbeResult.failure("UNKNOWN", "PROTOCOL");
        }
        if (root == null || !root.isObject()) {
            return ProbeResult.failure("UNKNOWN", "PROTOCOL");
        }
        String version = root.path("version").path("name").isTextual()
                ? root.path("version").path("name").asText() : null;
        JsonNode players = root.path("players");
        boolean hasPlayers = players.has("online") && players.has("max");
        int online = hasPlayers ? players.path("online").asInt(0) : 0;
        int max = hasPlayers ? players.path("max").asInt(0) : 0;
        String motd = flattenText(root.path("description"));

        String status;
        if (version != null && hasPlayers) {
            status = "AVAILABLE";
        } else {
            // 服务器在线（握手通了）但没报全信息，比如还在启动、或者装了什么奇怪的代理
            status = "DEGRADED";
        }
        return new ProbeResult(status, null, version, motd, online, max, latencyMs);
    }

    /** description 可能是字符串、{text:…}、{extra:[…]}，把可读文本拼出来。 */
    private static String flattenText(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (node.isTextual()) {
            return node.asText();
        }
        StringBuilder sb = new StringBuilder();
        appendText(node, sb);
        String text = sb.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static void appendText(JsonNode node, StringBuilder sb) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return;
        }
        if (node.isTextual()) {
            sb.append(node.asText());
            return;
        }
        if (node.has("text")) {
            sb.append(node.path("text").asText(""));
        }
        if (node.has("translate")) {
            sb.append(node.path("translate").asText(""));
        }
        JsonNode extra = node.path("extra");
        if (extra.isArray()) {
            for (JsonNode child : extra) {
                appendText(child, sb);
            }
        }
        if (node.isArray()) {
            for (JsonNode child : node) {
                appendText(child, sb);
            }
        }
    }

    /** `host` 或 `host:port` 里的主机部分；空白清理掉。 */
    static String parseHost(String target) {
        if (target == null) {
            return null;
        }
        String trimmed = target.trim();
        int colon = lastColonOutsideBrackets(trimmed);
        if (colon > 0) {
            trimmed = trimmed.substring(0, colon);
        }
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed.trim();
    }

    /** `host:port` 里的端口；没写或写了非法值就回落到 defaultPort，绝不臆造。 */
    static int parsePort(String target, int defaultPort) {
        if (target == null) {
            return defaultPort;
        }
        String trimmed = target.trim();
        int colon = lastColonOutsideBrackets(trimmed);
        if (colon <= 0 || colon == trimmed.length() - 1) {
            return defaultPort;
        }
        String candidate = trimmed.substring(colon + 1).trim();
        try {
            int port = Integer.parseInt(candidate);
            return port > 0 && port <= 65535 ? port : defaultPort;
        } catch (NumberFormatException e) {
            return defaultPort;
        }
    }

    private static int lastColonOutsideBrackets(String value) {
        int depth = 0;
        int found = -1;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '[') depth++;
            else if (c == ']') depth = Math.max(0, depth - 1);
            else if (c == ':' && depth == 0) found = i;
        }
        return found;
    }

    private static void writeVarInt(OutputStream out, int value) throws IOException {
        while (true) {
            int b = value & 0x7F;
            value >>>= 7;
            if (value != 0) {
                out.write(b | 0x80);
            } else {
                out.write(b);
                return;
            }
        }
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int num = 0;
        int shift = 0;
        while (true) {
            int b = in.readByte() & 0xFF;
            num |= (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return num;
            }
            shift += 7;
            if (shift > 35) {
                throw new IOException("varint too big");
            }
        }
    }
}

/** 一次探测的结果；失败时人数为 0、延迟为 null，绝不留半截伪造数据。 */
class ProbeResult {
    final String status;
    final String failureKind;
    final String version;
    final String motd;
    final int onlinePlayers;
    final int maxPlayers;
    final Integer latencyMs;

    ProbeResult(String status, String failureKind, String version, String motd,
                int onlinePlayers, int maxPlayers, Integer latencyMs) {
        this.status = status;
        this.failureKind = failureKind;
        this.version = version;
        this.motd = motd;
        this.onlinePlayers = onlinePlayers;
        this.maxPlayers = maxPlayers;
        this.latencyMs = latencyMs;
    }

    static ProbeResult failure(String status, String failureKind) {
        return new ProbeResult(status, failureKind, null, null, 0, 0, null);
    }

    boolean succeeded() {
        return "AVAILABLE".equals(status) || "DEGRADED".equals(status);
    }
}
