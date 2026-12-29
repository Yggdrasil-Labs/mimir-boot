package com.yggdrasil.labs.mybatis.typehandler;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.springframework.util.StringUtils;

import com.yggdrasil.labs.common.exception.ErrorCode;
import com.yggdrasil.labs.common.exception.SystemException;
import com.yggdrasil.labs.mybatis.crypto.CryptoKeyProvider;
import com.yggdrasil.labs.mybatis.crypto.CryptoUtils;

/**
 * 通用字段加解密 TypeHandler 基类。
 *
 * <p>使用带随机 IV 的 {@code AES/GCM/NoPadding}（支持兼容 v1 密文与绑定应用级 context AAD 的 v2 密文）；启用时须通过配置或 {@link
 * CryptoKeyProvider} 提供稳定的 128/192/256 位 Base64 AES 密钥并妥善管理密钥轮换。
 */
public abstract class AbstractCryptoTypeHandler<T> extends BaseTypeHandler<T> {

    private final CryptoKeyProvider keyProvider;
    private final String cryptoContext;
    private final boolean cryptoV2WriteEnabled;

    protected AbstractCryptoTypeHandler(CryptoKeyProvider keyProvider) {
        this(keyProvider, null, false);
    }

    protected AbstractCryptoTypeHandler(CryptoKeyProvider keyProvider, String cryptoContext) {
        this(keyProvider, cryptoContext, false);
    }

    protected AbstractCryptoTypeHandler(
            CryptoKeyProvider keyProvider, String cryptoContext, boolean cryptoV2WriteEnabled) {
        if (cryptoV2WriteEnabled && !StringUtils.hasText(cryptoContext)) {
            throw new IllegalStateException(
                    "启用 MyBatis v2 密文写入时必须配置 mimir.boot.mybatis.crypto-context");
        }
        this.keyProvider = keyProvider;
        this.cryptoContext = cryptoContext;
        this.cryptoV2WriteEnabled = cryptoV2WriteEnabled;
    }

    protected abstract String toString(T value);

    protected abstract T fromString(String value);

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, T parameter, JdbcType jdbcType)
            throws SQLException {
        String plaintext = toString(parameter);
        String encrypted =
                cryptoV2WriteEnabled
                        ? CryptoUtils.encrypt(plaintext, keyProvider.getKey(), cryptoContext)
                        : CryptoUtils.encrypt(plaintext, keyProvider.getKey());
        ps.setString(i, encrypted);
    }

    @Override
    public T getNullableResult(ResultSet rs, String columnName) throws SQLException {
        String encrypted = rs.getString(columnName);
        return decryptAndParse(encrypted);
    }

    @Override
    public T getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        String encrypted = rs.getString(columnIndex);
        return decryptAndParse(encrypted);
    }

    @Override
    public T getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        String encrypted = cs.getString(columnIndex);
        return decryptAndParse(encrypted);
    }

    private T decryptAndParse(String encrypted) {
        if (encrypted == null || encrypted.isEmpty()) {
            return null;
        }
        String decrypted;
        try {
            decrypted =
                    encrypted.startsWith("v2:")
                            ? CryptoUtils.decrypt(encrypted, keyProvider.getKey(), cryptoContext)
                            : CryptoUtils.decrypt(encrypted, keyProvider.getKey());
        } catch (Exception e) {
            throw new SystemException(ErrorCode.SYSTEM_ERROR, e);
        }
        return parseDecryptedValue(decrypted);
    }

    // 数值等类型转换异常会携带解密后的敏感明文，不能保留原始 cause。
    @SuppressWarnings("PMD.PreserveStackTrace")
    private T parseDecryptedValue(String decrypted) {
        try {
            return fromString(decrypted);
        } catch (RuntimeException e) {
            throw new SystemException(ErrorCode.SYSTEM_ERROR.getCode(), "加密字段值类型转换失败");
        }
    }
}
