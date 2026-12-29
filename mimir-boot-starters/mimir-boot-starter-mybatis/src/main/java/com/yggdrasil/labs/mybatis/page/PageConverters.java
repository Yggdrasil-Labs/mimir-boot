package com.yggdrasil.labs.mybatis.page;

import java.io.Serializable;
import java.util.List;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yggdrasil.labs.common.page.PageRequest;
import com.yggdrasil.labs.common.page.PageResult;

/** 在公共分页模型与 MyBatis-Plus 分页对象之间转换。 */
public final class PageConverters {

    private PageConverters() {}

    /**
     * 校正分页请求并创建 MyBatis-Plus 分页对象。
     *
     * <p>转换前复用 {@link PageRequest#getOffset()} 校验偏移量是否超出 {@code long} 范围，避免关闭 COUNT
     * 时大页码静默回退首页；若调用方直接构造原生 {@link Page}，须自行承担页码与偏移量边界校验。
     *
     * @throws IllegalArgumentException 分页偏移量超出 {@code long} 范围
     */
    public static <T> Page<T> toMybatisPage(PageRequest request) {
        if (request == null) {
            request = new PageRequest();
        }
        request.getOffset();
        long current = request.getPageIndex();
        long size = request.getPageSize();
        return new Page<>(current, size);
    }

    /** 保留记录及页码信息，转换为公共分页结果。 */
    public static <T extends Serializable> PageResult<T> toPageResult(IPage<T> page) {
        if (page == null) {
            throw new IllegalArgumentException("page 不能为 null");
        }
        List<T> records = page.getRecords();
        long total = page.getTotal();
        long current = page.getCurrent();
        long size = page.getSize();
        return new PageResult<>(records, total, current, size);
    }
}
