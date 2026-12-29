package com.yggdrasil.labs.common.page;

import java.io.Serial;
import java.io.Serializable;

import com.yggdrasil.labs.common.constant.CommonConstants;
import com.yggdrasil.labs.common.enums.OrderDirection;

import lombok.Data;

/**
 * 分页请求参数
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@Data
public class PageRequest implements Serializable {

    @Serial private static final long serialVersionUID = 1L;

    /** 页码（从1开始） */
    private Long pageIndex = CommonConstants.DEFAULT_PAGE_NUMBER;

    /** 页大小 */
    private Long pageSize = CommonConstants.DEFAULT_PAGE_SIZE;

    /** 排序字段 */
    private String orderBy;

    /** 排序方向 */
    private String orderDirection = OrderDirection.ASC.getCode();

    /** 构造方法 */
    public PageRequest() {
        // 默认值已在字段初始化时设置，无需额外处理
    }

    /**
     * 构造方法
     *
     * @param pageIndex 页码（从1开始）
     * @param pageSize 页大小
     */
    // 保留既有构造期间调用可覆盖校验方法的扩展行为。
    @SuppressWarnings("PMD.ConstructorCallsOverridableMethod")
    public PageRequest(Long pageIndex, Long pageSize) {
        this.pageIndex = pageIndex;
        this.pageSize = pageSize;
        validateAndCorrect();
    }

    /**
     * 构造方法
     *
     * @param pageIndex 页码（从1开始）
     * @param pageSize 页大小
     * @param orderBy 排序字段
     * @param orderDirection 排序方向
     */
    // 保留既有构造期间调用可覆盖校验方法的扩展行为。
    @SuppressWarnings("PMD.ConstructorCallsOverridableMethod")
    public PageRequest(Long pageIndex, Long pageSize, String orderBy, String orderDirection) {
        this.pageIndex = pageIndex;
        this.pageSize = pageSize;
        this.orderBy = orderBy;
        this.orderDirection = orderDirection;
        validateAndCorrect();
    }

    /** 设置页码并校正无效值 */
    public void setPageIndex(Long pageIndex) {
        this.pageIndex = pageIndex;
        validateAndCorrect();
    }

    /** 设置页大小并校正无效值或限制上限 */
    public void setPageSize(Long pageSize) {
        this.pageSize = pageSize;
        validateAndCorrect();
    }

    /** 设置排序方向并校正无效值 */
    public void setOrderDirection(String orderDirection) {
        this.orderDirection = orderDirection;
        validateAndCorrect();
    }

    /**
     * 获取偏移量
     *
     * @return 偏移量
     */
    public Long getOffset() {
        validateAndCorrect();
        try {
            return Math.multiplyExact(pageIndex - 1, pageSize);
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("分页偏移量超出 Long 范围", exception);
        }
    }

    /**
     * 验证并修正分页参数
     *
     * <p>自动校验分页参数的有效性，非法值按以下规则修正：
     *
     * <ul>
     *   <li>页码必须 >= 1，否则修正为默认值 1
     *   <li>每页大小必须在 1 到 MAX_PAGE_SIZE（1000）之间；小于 1 或为 null 时修正为默认值 10，超过上限时截断为 MAX_PAGE_SIZE
     *   <li>排序方向必须是 ASC 或 DESC，否则修正为默认 ASC
     * </ul>
     */
    public void validateAndCorrect() {
        if (this.pageIndex == null || this.pageIndex < 1) {
            this.pageIndex = CommonConstants.DEFAULT_PAGE_NUMBER;
        }
        if (this.pageSize == null || this.pageSize < 1) {
            this.pageSize = CommonConstants.DEFAULT_PAGE_SIZE;
        }
        if (this.pageSize > CommonConstants.MAX_PAGE_SIZE) {
            this.pageSize = CommonConstants.MAX_PAGE_SIZE;
        }
        // 验证排序方向，使用枚举进行校验
        if (this.orderDirection == null
                || (!OrderDirection.isAsc(this.orderDirection)
                        && !OrderDirection.isDesc(this.orderDirection))) {
            this.orderDirection = OrderDirection.ASC.getCode();
        }
    }

    /**
     * 创建分页请求（自动校验）
     *
     * @param pageIndex 页码（从1开始）
     * @param pageSize 页大小
     * @return 分页请求（已校验）
     */
    public static PageRequest of(Long pageIndex, Long pageSize) {
        return new PageRequest(pageIndex, pageSize);
    }

    /**
     * 创建分页请求（自动校验）
     *
     * @param pageIndex 页码（从1开始）
     * @param pageSize 页大小
     * @param orderBy 排序字段
     * @param orderDirection 排序方向
     * @return 分页请求（已校验）
     */
    public static PageRequest of(
            Long pageIndex, Long pageSize, String orderBy, String orderDirection) {
        return new PageRequest(pageIndex, pageSize, orderBy, orderDirection);
    }
}
