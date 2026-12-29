package com.yggdrasil.labs.log.converter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * 预置敏感信息脱敏规则枚举
 *
 * <p>提供了常见的敏感信息脱敏规则，用户可以选择启用
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
public enum SensitiveDataPattern {

    /** 密码相关字段 */
    PASSWORD(
            "password",
            "(?i)((?:password|pwd|passwd|%70assword|密码)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** Token 相关字段 */
    TOKEN(
            "token",
            "(?i)((?:token|access_token|refresh_token)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** 密钥相关字段 */
    SECRET(
            "secret",
            "(?i)((?:secret|private_key|privateKey|secret_key|secretKey|access_key|accessKey|%73ecretKey|私钥)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** API Key 相关字段 */
    API_KEY(
            "api_key",
            "(?i)((?:apikey|api_key|app_key)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** 账号相关字段 */
    ACCOUNT(
            "account",
            "(?i)((?:account|accountId|account_id|账号)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** 身份证相关字段 */
    ID_CARD(
            "id_card",
            "(?i)((?:idcard|id_card|身份证)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** 手机号相关字段 */
    PHONE(
            "phone",
            "(?i)((?:phone|mobile|tel|手机|电话)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** 银行卡相关字段 */
    BANK_CARD(
            "bank_card",
            "(?i)((?:bankcard|bank_card|银行卡)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** 邮箱相关字段 */
    EMAIL(
            "email",
            "(?i)((?:email|mail)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** 姓名相关字段 */
    NAME(
            "name",
            "(?i)((?:name|realname|真实姓名)\\\"?\\s*[=:])\\s*(?:\\\"[^\\\"]*\\\"|'[^']*'|[^,}\\]\\s]+)"),

    /** 纯身份证号（18位优先，再匹配15位） */
    ID_CARD_NUMBER("id_card_number", "\\d{18}|\\d{15}"),

    /** 纯手机号（11位） */
    PHONE_NUMBER("phone_number", "1[3-9]\\d{9}"),

    /** 纯银行卡号（16-19位） */
    BANK_CARD_NUMBER("bank_card_number", "\\d{16,19}"),

    /** 纯邮箱地址（左边界负向断言 + 占有量词消除超长无 @ 文本的多项式回溯） */
    EMAIL_ADDRESS(
            "email_address",
            "(?<![a-zA-Z0-9._%+-])[a-zA-Z0-9._%+-]++@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}");

    private static final List<String> PASSWORD_KEYS =
            List.of("password", "pwd", "passwd", "%70assword", "密码");
    private static final List<String> TOKEN_KEYS =
            List.of("token", "access_token", "refresh_token");
    private static final List<String> SECRET_KEYS =
            List.of(
                    "secret",
                    "private_key",
                    "privateKey",
                    "secret_key",
                    "secretKey",
                    "access_key",
                    "accessKey",
                    "%73ecretKey",
                    "私钥");
    private static final List<String> API_KEY_KEYS = List.of("apikey", "api_key", "app_key");
    private static final List<String> ACCOUNT_KEYS =
            List.of("account", "accountId", "account_id", "账号");
    private static final List<String> ID_CARD_KEYS = List.of("idcard", "id_card", "身份证");
    private static final List<String> PHONE_KEYS = List.of("phone", "mobile", "tel", "手机", "电话");
    private static final List<String> BANK_CARD_KEYS = List.of("bankcard", "bank_card", "银行卡");
    private static final List<String> EMAIL_KEYS = List.of("email", "mail");
    private static final List<String> NAME_KEYS = List.of("name", "realname", "真实姓名");

    /** 规则名称 */
    private final String name;

    /** 正则表达式 */
    private final String pattern;

    SensitiveDataPattern(String name, String pattern) {
        this.name = name;
        this.pattern = pattern;
    }

    public String getName() {
        return name;
    }

    /**
     * 获取参考正则表达式。
     *
     * <p>说明：内置 10 组字段型规则在 {@link SensitiveDataConverter} 运行时由键值扫描器执行；纯模式规则直接按本正则匹配。
     */
    public String getPattern() {
        return pattern;
    }

    static List<String> keyValueFieldNames(Collection<SensitiveDataPattern> patterns) {
        List<String> keys = new ArrayList<>();
        for (SensitiveDataPattern pattern : patterns) {
            List<String> fieldNames =
                    switch (pattern) {
                        case PASSWORD -> PASSWORD_KEYS;
                        case TOKEN -> TOKEN_KEYS;
                        case SECRET -> SECRET_KEYS;
                        case API_KEY -> API_KEY_KEYS;
                        case ACCOUNT -> ACCOUNT_KEYS;
                        case ID_CARD -> ID_CARD_KEYS;
                        case PHONE -> PHONE_KEYS;
                        case BANK_CARD -> BANK_CARD_KEYS;
                        case EMAIL -> EMAIL_KEYS;
                        case NAME -> NAME_KEYS;
                        default -> List.of();
                    };
            keys.addAll(fieldNames);
        }
        keys.sort(Comparator.comparingInt(String::length).reversed());
        return List.copyOf(keys);
    }

    /** 根据名称查找枚举 */
    public static SensitiveDataPattern fromName(String name) {
        for (SensitiveDataPattern pattern : values()) {
            if (pattern.name.equalsIgnoreCase(name)) {
                return pattern;
            }
        }
        return null;
    }
}
