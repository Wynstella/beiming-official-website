package cn.beiming.core;

/**
 * 个人数据导出的分片贡献者。
 *
 * <p>每个模块在**自己包里**实现，只把自己那一类数据交出来；聚合层不直查别的模块的表。
 * 新增一类数据 = 新增一个实现，不改聚合层与响应结构。
 */
public interface UserDataContributor {

    /** 片段名，响应里 sections[].section，例如 account / profile / notifications。 */
    String section();

    /** 排序权重，小的在前；同一数值按 section 名字排序，保证输出稳定。 */
    default int order() {
        return 100;
    }

    /** 当前用户的片段数据；没有数据返回 null（section 仍会出现在响应里）。 */
    Object exportData(String userId);
}
