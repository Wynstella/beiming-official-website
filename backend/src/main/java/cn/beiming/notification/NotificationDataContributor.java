package cn.beiming.notification;

import cn.beiming.core.UserDataContributor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 个人数据导出：最近 100 条站内消息。 */
@Component
class NotificationDataContributor implements UserDataContributor {

    // 通知列表契约的 pageSize 上限是 100，超过会 400/40001
    private static final int LIMIT = 100;

    private final NotificationStore store;

    NotificationDataContributor(NotificationStore store) {
        this.store = store;
    }

    @Override
    public String section() {
        return "notifications";
    }

    @Override
    public int order() {
        return 30;
    }

    @Override
    public Object exportData(String userId) {
        Map<String, Object> page = store.currentUserMessages(userId, 1, LIMIT, null, null, null, false, "createdAt_desc");
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("items", page.getOrDefault("items", List.of()));
        row.put("total", page.getOrDefault("total", 0));
        // 超过一页就明说，别让用户以为导全了
        row.put("truncated", ((Number) page.getOrDefault("total", 0)).intValue() > LIMIT);
        return row;
    }
}
