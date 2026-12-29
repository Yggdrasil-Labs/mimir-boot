package com.yggdrasil.labs.mybatis.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 标记在 {@code SQL.JSON} 日志输出时需要脱敏的敏感字段。
 *
 * <p>运行时脱敏仅扫描传入 SQL 参数对象（Entity、DTO、Query 或编译到字段上的 Record 组件）的字段（{@link ElementType#FIELD}）；直接标注在
 * Mapper 接口或普通方法形参（{@link ElementType#PARAMETER}）上不会触发 SQL 日志脱敏（保留 {@code PARAMETER} 目标仅为向后兼容）。
 */
@Documented
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface SensitiveField {

    /** 脱敏策略 */
    MaskStrategy strategy() default MaskStrategy.ALL;

    /** 自定义脱敏字符（当 strategy 为 CUSTOM 时有效） */
    String replacement() default "****";

    /** 支持的字段脱敏策略。 */
    enum MaskStrategy {
        /** 全部脱敏 */
        ALL,
        /** 标准 11 位保留前 3 位后 4 位；非标准长度保守保留前 3 位后 2 位，过短值整体替换为掩码 */
        PHONE,
        /** 标准 15/18 位保留前 6 位后 4 位；非标准长度保守保留前 4 位后 4 位，过短值整体替换为掩码 */
        ID_CARD,
        /** 标准 16/19 位保留前 4 位后 4 位；非标准长度保守保留前 3 位后 3 位，过短值整体替换为掩码 */
        BANK_CARD,
        /** 邮箱脱敏（{@code @} 前不足 2 位或格式无效时整体替换为掩码） */
        EMAIL,
        /** 自定义 */
        CUSTOM
    }
}
