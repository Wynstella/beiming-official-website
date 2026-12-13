package cn.beiming.serverstatus;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2026-12-13：线路/采集源的 PATCH 文档写着能改 primary、adminNote、startedAt，
 * 但实现里一个都没处理 —— 运营把首屏入口从地址1挪到地址4，接口回 200 success，
 * 库里 primary 还是老样子。这类「文档有、代码无」的字段最容易被当成前端 bug，
 * 所以直接锁在 Store 层，绕开 HTTP 也就绕不开它。
 */
class ServerStatusPatchFieldCoverageTest {

    private static ServerStatusStore store() {
        ServerStatusStore store = new ServerStatusStore(new NoopServerStatusPersistence());
        return store;
    }

    private static AuthUser admin() {
        return new AuthUser("usr_admin", "admin", java.util.Set.of("ADMIN"), "ACTIVE");
    }

    @Test
    void patchLineActuallyMovesPrimaryAndAdminNote() {
        ServerStatusStore store = store();
        // Map.of 里混了 String/Boolean，推断出的 get() 返回类型是交集类型，得先落到 Map 变量再取。
        Map<String, Object> created = store.createLine(null, admin(), Map.of(
                "name", "地址一", "entryAddress", "v4.mc-1.beiming.games", "checkTarget", "v4.mc-1.beiming.games",
                "primary", true, "reason", "seed"));
        String lineId = String.valueOf(created.get("lineId"));

        store.createLine(null, admin(), Map.of(
                "name", "地址四", "entryAddress", "v4.mc-4.beiming.games", "checkTarget", "v4.mc-4.beiming.games",
                "reason", "seed"));

        Map<String, Object> patched = store.patchLine(null, admin(), lineId, Map.of(
                "primary", false, "adminNote", "上游判定无对应服务器", "reason", "挪走首屏入口"));

        assertThat(patched.get("primary")).isEqualTo(false);
        assertThat(patched.get("adminNote")).isEqualTo("上游判定无对应服务器");
    }

    @Test
    void patchSourceActuallyAppliesPrimaryAndAdminNote() {
        ServerStatusStore store = store();
        Map<String, Object> created = store.createSource(null, admin(), Map.of(
                "instanceName", "survival-main", "displayName", "生存主服", "instanceKind", "SURVIVAL",
                "sourceType", "MANUAL", "target", "v4.mc-4.beiming.games", "primary", true,
                "reason", "seed"));
        String sourceId = String.valueOf(created.get("sourceId"));

        Map<String, Object> patched = store.patchSource(null, admin(), sourceId, Map.of(
                "primary", false, "adminNote", "换主入口", "reason", "收敛首屏入口"));

        assertThat(patched.get("primary")).isEqualTo(false);
        assertThat(patched.get("adminNote")).isEqualTo("换主入口");
    }

    /**
     * 2026-12-13：线路从没被探测过时，「最近检查」必须是 null。
     * 原来它取的是 updatedAt（记录被创建/改过的时间），访客读成了「刚刚检查过，正常」。
     */
    @Test
    void lastCheckedAtIsNullUntilARealSnapshotExists() {
        ServerStatusStore store = store();
        Map<String, Object> created = store.createLine(null, admin(), Map.of(
                "name", "地址四", "entryAddress", "v4.mc-4.beiming.games", "checkTarget", "v4.mc-4.beiming.games",
                "reason", "seed"));

        List<Map<String, Object>> items = (List<Map<String, Object>>) store.publicLines(Map.of()).get("items");
        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("lastCheckedAt")).isNull();
        assertThat(items.get(0).get("status")).isEqualTo("UNKNOWN");
    }

    @Test
    void publicLineViewExposesPrimaryButNeverCheckTarget() {
        ServerStatusStore store = store();
        store.createLine(null, admin(), Map.of(
                "name", "地址四", "entryAddress", "v4.mc-4.beiming.games", "checkTarget", "v4.mc-4.beiming.games",
                "primary", true, "reason", "seed"));

        List<Map<String, Object>> items = store.publicLines(Map.of()).entrySet().stream()
                .filter(entry -> "items".equals(entry.getKey()))
                .map(entry -> (List<Map<String, Object>>) entry.getValue())
                .findFirst().orElseThrow();

        assertThat(items).hasSize(1);
        assertThat(items.get(0).get("primary")).isEqualTo(true);
        // checkTarget 属后台字段，公开视图绝不能带出去（API 文档明令拒绝）。
        assertThat(items.get(0)).doesNotContainKey("checkTarget");
        assertThat(items.get(0)).doesNotContainKey("target");
    }
}
