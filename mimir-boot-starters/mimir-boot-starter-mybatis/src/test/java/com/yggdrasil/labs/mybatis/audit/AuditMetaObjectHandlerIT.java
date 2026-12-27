package com.yggdrasil.labs.mybatis.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;

import org.apache.ibatis.reflection.MetaObject;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.mapper.MapperFactoryBean;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.baomidou.mybatisplus.core.handlers.MetaObjectHandler;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yggdrasil.labs.mybatis.config.MybatisPlusAuditConfiguration;

class AuditMetaObjectHandlerIT {

    private static final LocalDateTime OLD_UPDATE_TIME = LocalDateTime.of(2020, 1, 1, 0, 0);

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(
                                    MybatisPlusAuditConfiguration.class,
                                    MybatisPlusAutoConfiguration.class))
                    .withUserConfiguration(AuditTestConfiguration.class);

    @Test
    void sequentialUpdatesOverwritePreviousAuditorAndTimestampWhileKeepingCreateFields() {
        AtomicReference<String> currentAuditor = new AtomicReference<>("alice");
        AtomicBoolean failAuditor = new AtomicBoolean();
        runner.withBean(
                        AuditorProvider.class,
                        () ->
                                () -> {
                                    if (failAuditor.get()) {
                                        throw new IllegalStateException("auditor unavailable");
                                    }
                                    return currentAuditor.get();
                                })
                .run(
                        context -> {
                            JdbcTemplate jdbc = new JdbcTemplate(context.getBean(DataSource.class));
                            createTables(jdbc);
                            AuditRecordMapper mapper = context.getBean(AuditRecordMapper.class);

                            AuditRecord auditRecord = new AuditRecord();
                            auditRecord.id = 1L;
                            auditRecord.name = "initial";
                            assertEquals(1, mapper.insert(auditRecord));

                            AuditRecord inserted = mapper.selectById(1L);
                            assertEquals("alice", inserted.createBy);
                            assertEquals("alice", inserted.updateBy);
                            LocalDateTime originalCreateTime = inserted.createTime;

                            // 固定写入历史更新时间，避免依赖真实时钟睡眠。
                            jdbc.update(
                                    "UPDATE audit_record SET update_time = ? WHERE id = 1",
                                    OLD_UPDATE_TIME);
                            AuditRecord loadedForBob = mapper.selectById(1L);
                            assertEquals("alice", loadedForBob.updateBy);
                            assertEquals(OLD_UPDATE_TIME, loadedForBob.updateTime);

                            currentAuditor.set("bob");
                            loadedForBob.name = "updated-by-bob";
                            assertEquals(1, mapper.updateById(loadedForBob));

                            AuditRecord afterBob = mapper.selectById(1L);
                            assertEquals("alice", afterBob.createBy);
                            assertEquals(originalCreateTime, afterBob.createTime);
                            assertEquals("bob", afterBob.updateBy);
                            assertNotEquals(OLD_UPDATE_TIME, afterBob.updateTime);
                            assertTrue(afterBob.updateTime.isAfter(OLD_UPDATE_TIME));

                            // 空值更新仍正常填充
                            AuditRecord nullFields = new AuditRecord();
                            nullFields.id = 1L;
                            nullFields.name = "updated-with-nulls";
                            assertEquals(1, mapper.updateById(nullFields));
                            AuditRecord afterNullUpdate = mapper.selectById(1L);
                            assertEquals("bob", afterNullUpdate.updateBy);
                            assertEquals("alice", afterNullUpdate.createBy);

                            // 审计人提供器抛异常时回退 system 并覆盖旧值
                            failAuditor.set(true);
                            afterNullUpdate.name = "updated-on-failure";
                            assertEquals(1, mapper.updateById(afterNullUpdate));
                            AuditRecord afterFailure = mapper.selectById(1L);
                            assertEquals("system", afterFailure.updateBy);
                            assertEquals("alice", afterFailure.createBy);
                        });
    }

    @Test
    void unmanagedAndTypeMismatchedUpdateFieldsAreLeftUntouched() {
        runner.withBean(AuditorProvider.class, () -> () -> "carol")
                .run(
                        context -> {
                            JdbcTemplate jdbc = new JdbcTemplate(context.getBean(DataSource.class));
                            createTables(jdbc);
                            UnmanagedAuditMapper unmanagedMapper =
                                    context.getBean(UnmanagedAuditMapper.class);
                            MismatchedAuditMapper mismatchedMapper =
                                    context.getBean(MismatchedAuditMapper.class);

                            UnmanagedAuditRecord unmanaged = new UnmanagedAuditRecord();
                            unmanaged.id = 10L;
                            unmanaged.updateBy = "keep-me";
                            unmanaged.updateTime = OLD_UPDATE_TIME;
                            assertEquals(1, unmanagedMapper.insert(unmanaged));

                            UnmanagedAuditRecord loadedUnmanaged = unmanagedMapper.selectById(10L);
                            assertEquals(1, unmanagedMapper.updateById(loadedUnmanaged));
                            UnmanagedAuditRecord afterUnmanaged = unmanagedMapper.selectById(10L);
                            assertEquals("keep-me", afterUnmanaged.updateBy);
                            assertEquals(OLD_UPDATE_TIME, afterUnmanaged.updateTime);

                            MismatchedAuditRecord mismatched = new MismatchedAuditRecord();
                            mismatched.id = 20L;
                            mismatched.updateBy = 999L;
                            mismatched.updateTime = OLD_UPDATE_TIME;
                            assertEquals(1, mismatchedMapper.insert(mismatched));

                            MismatchedAuditRecord loadedMismatched =
                                    mismatchedMapper.selectById(20L);
                            assertEquals(1, mismatchedMapper.updateById(loadedMismatched));
                            MismatchedAuditRecord afterMismatched =
                                    mismatchedMapper.selectById(20L);
                            assertEquals(999L, afterMismatched.updateBy);
                            assertTrue(afterMismatched.updateTime.isAfter(OLD_UPDATE_TIME));
                        });
    }

    @Test
    void customMetaObjectHandlerOverridesDefaultAuditHandler() {
        MetaObjectHandler custom =
                new MetaObjectHandler() {
                    @Override
                    public void insertFill(MetaObject metaObject) {
                        setFieldValByName("updateBy", "custom-insert", metaObject);
                    }

                    @Override
                    public void updateFill(MetaObject metaObject) {
                        setFieldValByName("updateBy", "custom-update", metaObject);
                    }
                };
        runner.withBean(MetaObjectHandler.class, () -> custom)
                .run(
                        context -> {
                            JdbcTemplate jdbc = new JdbcTemplate(context.getBean(DataSource.class));
                            createTables(jdbc);
                            AuditRecordMapper mapper = context.getBean(AuditRecordMapper.class);

                            AuditRecord auditRecord = new AuditRecord();
                            auditRecord.id = 30L;
                            auditRecord.name = "custom";
                            assertEquals(1, mapper.insert(auditRecord));
                            assertEquals("custom-insert", mapper.selectById(30L).updateBy);
                            assertNull(mapper.selectById(30L).createBy);

                            AuditRecord loaded = mapper.selectById(30L);
                            loaded.name = "custom-2";
                            assertEquals(1, mapper.updateById(loaded));
                            assertEquals("custom-update", mapper.selectById(30L).updateBy);
                        });
    }

    private static void createTables(JdbcTemplate jdbc) {
        jdbc.execute(
                """
                CREATE TABLE audit_record (
                    id BIGINT PRIMARY KEY,
                    name VARCHAR(100),
                    create_by VARCHAR(64),
                    create_time TIMESTAMP,
                    update_by VARCHAR(64),
                    update_time TIMESTAMP
                )
                """);
        jdbc.execute(
                """
                CREATE TABLE unmanaged_audit_record (
                    id BIGINT PRIMARY KEY,
                    update_by VARCHAR(64),
                    update_time TIMESTAMP
                )
                """);
        jdbc.execute(
                """
                CREATE TABLE mismatched_audit_record (
                    id BIGINT PRIMARY KEY,
                    update_by BIGINT,
                    update_time TIMESTAMP
                )
                """);
    }

    @Configuration(proxyBeanMethods = false)
    static class AuditTestConfiguration {
        @Bean(destroyMethod = "destroy")
        SingleConnectionDataSource dataSource() {
            return new SingleConnectionDataSource(
                    "jdbc:h2:mem:audit_" + UUID.randomUUID() + ";MODE=MYSQL;DB_CLOSE_DELAY=-1",
                    "sa",
                    "",
                    true);
        }

        @Bean
        MapperFactoryBean<AuditRecordMapper> auditRecordMapper(
                org.apache.ibatis.session.SqlSessionFactory factory) {
            MapperFactoryBean<AuditRecordMapper> bean =
                    new MapperFactoryBean<>(AuditRecordMapper.class);
            bean.setSqlSessionFactory(factory);
            return bean;
        }

        @Bean
        MapperFactoryBean<UnmanagedAuditMapper> unmanagedAuditMapper(
                org.apache.ibatis.session.SqlSessionFactory factory) {
            MapperFactoryBean<UnmanagedAuditMapper> bean =
                    new MapperFactoryBean<>(UnmanagedAuditMapper.class);
            bean.setSqlSessionFactory(factory);
            return bean;
        }

        @Bean
        MapperFactoryBean<MismatchedAuditMapper> mismatchedAuditMapper(
                org.apache.ibatis.session.SqlSessionFactory factory) {
            MapperFactoryBean<MismatchedAuditMapper> bean =
                    new MapperFactoryBean<>(MismatchedAuditMapper.class);
            bean.setSqlSessionFactory(factory);
            return bean;
        }
    }

    @TableName("audit_record")
    static class AuditRecord {
        @TableId(type = IdType.INPUT)
        Long id;

        String name;

        @TableField(value = "create_by", fill = FieldFill.INSERT)
        String createBy;

        @TableField(value = "create_time", fill = FieldFill.INSERT)
        LocalDateTime createTime;

        @TableField(value = "update_by", fill = FieldFill.INSERT_UPDATE)
        String updateBy;

        @TableField(value = "update_time", fill = FieldFill.INSERT_UPDATE)
        LocalDateTime updateTime;
    }

    @TableName("unmanaged_audit_record")
    static class UnmanagedAuditRecord {
        @TableId(type = IdType.INPUT)
        Long id;

        @TableField("update_by")
        String updateBy;

        @TableField("update_time")
        LocalDateTime updateTime;
    }

    @TableName("mismatched_audit_record")
    static class MismatchedAuditRecord {
        @TableId(type = IdType.INPUT)
        Long id;

        @TableField(value = "update_by", fill = FieldFill.INSERT_UPDATE)
        Long updateBy;

        @TableField(value = "update_time", fill = FieldFill.INSERT_UPDATE)
        LocalDateTime updateTime;
    }

    interface AuditRecordMapper extends BaseMapper<AuditRecord> {}

    interface UnmanagedAuditMapper extends BaseMapper<UnmanagedAuditRecord> {}

    interface MismatchedAuditMapper extends BaseMapper<MismatchedAuditRecord> {}
}
