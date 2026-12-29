package com.yggdrasil.labs.mybatis.annotation;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.SOURCE;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * 标注在实体类上，在编译期自动生成 Mapper、Service、ServiceImpl。
 *
 * <p>目标类型必须是非 {@code abstract}、非 {@code private}、非泛型的具体类（否则编译期报错）。若实体类名以 {@code DO} 结尾，生成的类型名会自动剥离
 * {@code DO} 后缀，但泛型实体引用仍保留原类名。
 */
@Target(TYPE)
@Retention(SOURCE)
@Documented
public @interface AutoMybatis {
    /** 生成 Mapper 相对于实体类所在包的子包名（为空字符串时与实体类同包）。 */
    String mapperPackage() default "mapper";

    /** 生成 Service 相对于实体类所在包的子包名（为空字符串时与实体类同包）。 */
    String servicePackage() default "service";

    /** 生成 ServiceImpl 相对于实体类所在包的子包名（为空字符串时与实体类同包）。 */
    String serviceImplPackage() default "service.impl";

    /** 生成 Mapper 的类型名后缀。 */
    String mapperSuffix() default "Mapper";

    /** 生成 Service 的类型名后缀。 */
    String serviceSuffix() default "Service";

    /** 生成 ServiceImpl 的类型名后缀。 */
    String serviceImplSuffix() default "ServiceImpl";
}
