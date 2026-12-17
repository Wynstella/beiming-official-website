package cn.beiming.unifiedbackend;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 兜底异常处理器必须出声。
 *
 * <p>每个业务模块都有自己的 {@code @RestControllerAdvice}，兜底 {@code @ExceptionHandler(Exception.class)}
 * 只把未捕获异常包成该模块的统一错误码（50000 / 51300 / 53000 / 54800 …）。不记日志的话，
 * 任何一个缺陷都变成同一个无痕错误码，线上只能靠猜——2026-11-25 resource 51600、
 * 2026-12-05 guide 51900、2026-12-17 material 51700 都是这么撞上的。
 *
 * <p>本测试按源码扫描：每个兜底处理器的方法体里必须有 error/warn 级别的日志调用。
 */
class ExceptionHandlerLoggingGuardTest {

    private static final Pattern FALLBACK_HANDLER =
            Pattern.compile("@ExceptionHandler\\((?:Exception|Throwable)\\.class\\)");

    private static final Pattern LOG_CALL =
            Pattern.compile("\\b(?:LOG|log|logger|LOGGER)\\.(?:error|warn)\\s*\\(");

    private static final Pattern LOGGER_FACTORY = Pattern.compile("LoggerFactory\\.getLogger\\s*\\(");

    @Test
    void everyFallbackExceptionHandlerWritesALog() throws IOException {
        Path sourceRoot = serviceRoot().resolve("src/main/java/cn/beiming");
        List<String> silentHandlers = new ArrayList<>();

        try (Stream<Path> paths = Files.walk(sourceRoot)) {
            List<Path> javaFiles = paths
                    .filter(path -> path.toString().endsWith(".java"))
                    .toList();

            for (Path path : javaFiles) {
                String source = Files.readString(path);
                Matcher matcher = FALLBACK_HANDLER.matcher(source);
                while (matcher.find()) {
                    int lineStart = source.lastIndexOf('\n', matcher.start()) + 1;
                    String linePrefix = source.substring(lineStart, matcher.start());
                    if (linePrefix.contains("//") || linePrefix.contains("*")) {
                        continue;   // 注释里提到的示例不算
                    }
                    int brace = source.indexOf('{', matcher.end());
                    if (brace < 0) {
                        continue;
                    }
                    String body = methodBody(source, brace);
                    boolean logs = LOG_CALL.matcher(body).find() || LOGGER_FACTORY.matcher(body).find();
                    if (!logs) {
                        int line = source.substring(0, matcher.start()).split("\n", -1).length;
                        silentHandlers.add(serviceRoot().relativize(path).toString().replace('\\', '/')
                                + ":" + line);
                    }
                }
            }
        }

        assertThat(silentHandlers)
                .as("兜底 @ExceptionHandler(Exception.class) 必须 log.error/warn（含 requestId 与堆栈），"
                        + "否则该模块任何未捕获异常都是无痕错误码。缺日志的处理器：")
                .isEmpty();
    }

    private static String methodBody(String source, int braceIndex) {
        int depth = 0;
        for (int i = braceIndex; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(braceIndex, i + 1);
                }
            }
        }
        return source.substring(braceIndex);
    }

    private static Path serviceRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        if (Files.exists(current.resolve("pom.xml"))
                && Files.exists(current.resolve("src/main/java/cn/beiming/unifiedbackend/UnifiedBackendServiceApplication.java"))) {
            return current;
        }
        return current.resolve("backend").normalize();
    }
}
