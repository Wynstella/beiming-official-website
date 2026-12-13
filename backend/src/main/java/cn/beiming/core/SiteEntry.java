package cn.beiming.core;

/**
 * 站点可发现性条目：一条公开内容在站内的路径。
 *
 * <p>只承载 sitemap / feed 需要的四个字段，不暴露任何模块内部结构。
 * 更新时间为 ISO-8601 字符串，允许为空（模块自己决定拿哪个时间兜底）。
 */
public record SiteEntry(String path, String title, String summary, String updatedAt, String kind) {
}
