package com.yggdrasil.labs.common.util;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/** 日志内容清理工具，防止日志注入攻击。 */
public final class LogSanitizer {

    private static final Pattern NON_PRINTABLE_ASCII = Pattern.compile("[^\\x20-\\x7E]");
    private static final Pattern CONTROL_CHARS =
            Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F-\\x9F\\u2028\\u2029]");

    private LogSanitizer() {}

    /**
     * 日志安全清理（白名单策略）。
     *
     * <p>仅保留可打印 ASCII 字符 [\x20-\x7E]，删除其它所有字符（包括换行、回车、制表符、 以及所有非打印/控制类 Unicode 字符），防止通过特殊字符伪造日志条目。
     *
     * @param input 原始输入
     * @return 清理后的字符串，null 返回 "null"
     */
    public static String sanitize(String input) {
        if (input == null) {
            return "null";
        }
        return NON_PRINTABLE_ASCII.matcher(input).replaceAll("");
    }

    /** 对集合进行批量清理。 */
    public static List<String> sanitize(Collection<String> inputs) {
        if (inputs == null) {
            return List.of();
        }
        return inputs.stream().map(LogSanitizer::sanitize).toList();
    }

    /** 将控制字符转义为可见文本，例如换行符转义为 "\\n"。适合访问日志等场景。 */
    public static String escapeControls(String input) {
        if (input == null) {
            return null;
        }
        String escaped = input.replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
        // 其余不可见控制字符（含 ASCII DEL、C1 控制符及 Unicode 行/段分隔符）直接移除
        return CONTROL_CHARS.matcher(escaped).replaceAll("").trim();
    }

    /** 批量转义控制字符。 */
    public static List<String> escapeControls(Collection<String> inputs) {
        if (inputs == null) {
            return List.of();
        }
        return inputs.stream().map(LogSanitizer::escapeControls).toList();
    }
}
