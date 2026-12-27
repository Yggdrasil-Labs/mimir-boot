package com.yggdrasil.labs.mybatis.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.ibatis.executor.statement.StatementHandler;
import org.apache.ibatis.plugin.Interceptor;
import org.apache.ibatis.plugin.Intercepts;
import org.apache.ibatis.plugin.Invocation;
import org.apache.ibatis.plugin.Signature;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mybatis.spring.mapper.MapperFactoryBean;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.yggdrasil.labs.common.page.PageRequest;

class PageConvertersPaginationIT {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(MybatisPlusAutoConfiguration.class))
                    .withUserConfiguration(PaginationTestConfiguration.class);

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void paginationPathsReturnExpectedRowsAndRejectOverflowBeforeSql(boolean searchCount) {
        runner.run(
                context -> {
                    SingleConnectionDataSource ds =
                            context.getBean(SingleConnectionDataSource.class);
                    JdbcTemplate jdbc = new JdbcTemplate(ds);
                    jdbc.execute(
                            "CREATE TABLE page_item (id BIGINT PRIMARY KEY, label VARCHAR(32))");
                    for (int i = 1; i <= 5; i++) {
                        jdbc.update(
                                "INSERT INTO page_item (id, label) VALUES (?, ?)", i, "item-" + i);
                    }
                    PageItemMapper mapper = context.getBean(PageItemMapper.class);
                    SqlCounter counter = context.getBean(SqlCounter.class);

                    // 普通页
                    Page<PageItem> page1 = PageConverters.toMybatisPage(new PageRequest(1L, 2L));
                    page1.setSearchCount(searchCount);
                    Page<PageItem> result1 =
                            mapper.selectPage(
                                    page1,
                                    Wrappers.<PageItem>lambdaQuery().orderByAsc(PageItem::getId));
                    assertEquals(
                            List.of(1L, 2L),
                            result1.getRecords().stream().map(PageItem::getId).toList());
                    if (searchCount) {
                        assertEquals(5L, result1.getTotal());
                    }

                    // 末页
                    Page<PageItem> lastPage = PageConverters.toMybatisPage(new PageRequest(3L, 2L));
                    lastPage.setSearchCount(searchCount);
                    Page<PageItem> lastResult =
                            mapper.selectPage(
                                    lastPage,
                                    Wrappers.<PageItem>lambdaQuery().orderByAsc(PageItem::getId));
                    assertEquals(
                            List.of(5L),
                            lastResult.getRecords().stream().map(PageItem::getId).toList());

                    // 溢出页码在进入 SQL 前直接失败
                    counter.reset();
                    PageRequest overflow = new PageRequest(Long.MAX_VALUE / 2L + 2L, 2L);
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> selectOverflowPage(mapper, overflow, searchCount));
                    assertEquals(0, counter.count());
                    assertEquals(2L, result1.getSize());
                });
    }

    private static void selectOverflowPage(
            PageItemMapper mapper, PageRequest request, boolean searchCount) {
        Page<PageItem> page = PageConverters.toMybatisPage(request);
        page.setSearchCount(searchCount);
        mapper.selectPage(page, null);
    }

    @Configuration(proxyBeanMethods = false)
    static class PaginationTestConfiguration {
        @Bean(destroyMethod = "destroy")
        SingleConnectionDataSource dataSource() {
            return new SingleConnectionDataSource(
                    "jdbc:h2:mem:page_" + UUID.randomUUID() + ";MODE=MYSQL;DB_CLOSE_DELAY=-1",
                    "sa",
                    "",
                    true);
        }

        @Bean
        MybatisPlusInterceptor mybatisPlusInterceptor() {
            MybatisPlusInterceptor interceptor = new MybatisPlusInterceptor();
            interceptor.addInnerInterceptor(new PaginationInnerInterceptor(DbType.H2));
            return interceptor;
        }

        @Bean
        SqlCounter sqlCounter() {
            return new SqlCounter();
        }

        @Bean
        MapperFactoryBean<PageItemMapper> pageItemMapper(SqlSessionFactory factory) {
            MapperFactoryBean<PageItemMapper> bean = new MapperFactoryBean<>(PageItemMapper.class);
            bean.setSqlSessionFactory(factory);
            return bean;
        }
    }

    @Intercepts(
            @Signature(
                    type = StatementHandler.class,
                    method = "prepare",
                    args = {java.sql.Connection.class, Integer.class}))
    static class SqlCounter implements Interceptor {
        private final AtomicInteger count = new AtomicInteger();

        @Override
        public Object intercept(Invocation invocation) throws Throwable {
            count.incrementAndGet();
            return invocation.proceed();
        }

        void reset() {
            count.set(0);
        }

        int count() {
            return count.get();
        }
    }

    @TableName("page_item")
    static class PageItem {
        @TableId(type = IdType.INPUT)
        Long id;

        String label;

        Long getId() {
            return id;
        }
    }

    interface PageItemMapper extends BaseMapper<PageItem> {}
}
