package cn.beiming.export;

import cn.beiming.core.UserDataContributor;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 汇总各模块暴露的个人数据片段。
 *
 * <p>用 ApplicationContext 运行时取 contributor，不在构造器里注入 List ——
 * 否则「数据导出」会成为连接所有业务模块的新依赖边，容易成环。
 */
@Service
public class UserDataExportService {

    private final ApplicationContext context;

    public UserDataExportService(ApplicationContext context) {
        this.context = context;
    }

    public Map<String, Object> export(String userId) {
        List<UserDataContributor> contributors = new ArrayList<>(context.getBeansOfType(UserDataContributor.class).values());
        contributors.sort(Comparator.comparingInt(UserDataContributor::order)
                .thenComparing(UserDataContributor::section));

        List<Map<String, Object>> sections = new ArrayList<>();
        for (UserDataContributor contributor : contributors) {
            Object data = contributor.exportData(userId);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("section", contributor.section());
            row.put("data", data);
            row.put("truncated", readsTruncated(data));
            sections.add(row);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("generatedAt", Instant.now().toString());
        payload.put("userId", userId);
        payload.put("sections", sections);
        return payload;
    }

    /** 片段自己带 {@code truncated:true} 时透传，避免每个 contributor 重复定义 record。 */
    private boolean readsTruncated(Object data) {
        return data instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("truncated"));
    }
}
