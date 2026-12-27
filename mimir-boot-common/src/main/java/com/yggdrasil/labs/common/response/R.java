package com.yggdrasil.labs.common.response;

import java.io.Serial;
import java.io.Serializable;

import com.yggdrasil.labs.common.exception.ErrorCode;
import com.yggdrasil.labs.common.exception.ErrorDefinition;

import lombok.Data;

/**
 * 统一响应结果
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@Data
@SuppressWarnings(
        "java:S2157") // 仅用于 copyWithTraceId 内部通过 Object.clone 保留子类类型，不覆写 clone() 以避免触发 java:S2975。
public class R<T extends Serializable> implements Serializable, Cloneable {

    @Serial private static final long serialVersionUID = 1L;

    /** 响应码 */
    private String code;

    /** 响应信息 */
    private String message;

    /** 响应数据 */
    private T data;

    /** 时间戳 */
    private Long timestamp;

    /** 请求追踪ID */
    private String traceId;

    /** 构造方法 */
    public R() {
        this.timestamp = System.currentTimeMillis();
    }

    /**
     * 构造方法
     *
     * @param code 响应码
     * @param message 响应信息
     * @param data 响应数据
     */
    public R(String code, String message, T data) {
        this();
        this.code = code;
        this.message = message;
        this.data = data;
    }

    /**
     * 创建仅替换追踪 ID 的浅拷贝，保留运行时子类、时间戳及其余字段。业务数据仍与原响应共享。
     *
     * @param traceId 副本的追踪 ID
     * @return 当前响应的独立副本
     */
    public R<T> copyWithTraceId(String traceId) {
        try {
            // Object.clone 保留实际类型和泛型载荷，无需调用子类构造器或序列化业务数据。
            @SuppressWarnings("unchecked")
            R<T> copy = (R<T>) super.clone();
            copy.traceId = traceId;
            return copy;
        } catch (CloneNotSupportedException ex) {
            throw new AssertionError(ex);
        }
    }

    /**
     * 成功响应
     *
     * @param <T> 数据类型
     * @return 成功响应
     */
    public static <T extends Serializable> R<T> success() {
        return new R<>(ErrorCode.SUCCESS.getCode(), ErrorCode.SUCCESS.getMessage(), null);
    }

    /**
     * 成功响应
     *
     * @param data 数据
     * @param <T> 数据类型
     * @return 成功响应
     */
    public static <T extends Serializable> R<T> success(T data) {
        return new R<>(ErrorCode.SUCCESS.getCode(), ErrorCode.SUCCESS.getMessage(), data);
    }

    /**
     * 成功响应
     *
     * @param message 消息
     * @param data 数据
     * @param <T> 数据类型
     * @return 成功响应
     */
    public static <T extends Serializable> R<T> success(String message, T data) {
        return new R<>(ErrorCode.SUCCESS.getCode(), message, data);
    }

    /**
     * 失败响应
     *
     * @param code 错误码
     * @param message 错误信息
     * @param <T> 数据类型
     * @return 失败响应
     */
    public static <T extends Serializable> R<T> fail(String code, String message) {
        return new R<>(code, message, null);
    }

    /**
     * 失败响应
     *
     * @param message 错误信息
     * @param <T> 数据类型
     * @return 失败响应
     */
    public static <T extends Serializable> R<T> fail(String message) {
        return new R<>(ErrorCode.FAIL.getCode(), message, null);
    }

    /**
     * 按错误定义创建失败响应，使用默认消息
     *
     * @param error 错误定义，code 不能为空白或成功码
     * @param <T> 数据类型
     * @return 失败响应
     * @since 2.4.0
     */
    public static <T extends Serializable> R<T> failCode(ErrorDefinition error) {
        return failCode(error, null);
    }

    /**
     * 按错误定义创建失败响应
     *
     * @param error 错误定义，code 不能为空白或成功码
     * @param message 覆盖消息，为 null 时使用默认消息（默认消息也允许为 null）
     * @param <T> 数据类型
     * @return 失败响应
     * @since 2.4.0
     */
    public static <T extends Serializable> R<T> failCode(ErrorDefinition error, String message) {
        if (error == null) {
            throw new IllegalArgumentException("error 不能为 null");
        }
        String code = error.getCode();
        if (code == null || code.isBlank() || ErrorCode.SUCCESS.getCode().equals(code)) {
            throw new IllegalArgumentException("error.code 不能为空白或成功码: " + code);
        }
        return new R<>(code, message != null ? message : error.getMessage(), null);
    }

    /**
     * 判断是否成功
     *
     * @return 是否成功
     */
    public boolean isSuccess() {
        return ErrorCode.SUCCESS.getCode().equals(this.code);
    }

    /**
     * 判断是否失败
     *
     * @return 是否失败
     */
    public boolean isFail() {
        return !isSuccess();
    }
}
