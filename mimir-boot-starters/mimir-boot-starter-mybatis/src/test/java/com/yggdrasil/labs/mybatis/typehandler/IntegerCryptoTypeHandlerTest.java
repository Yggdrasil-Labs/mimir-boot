package com.yggdrasil.labs.mybatis.typehandler;

import static com.yggdrasil.labs.mybatis.typehandler.CryptoTypeHandlerSupport.assertLegacyAndV2Ciphertext;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.sql.ResultSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yggdrasil.labs.mybatis.crypto.CryptoKeyProvider;
import com.yggdrasil.labs.mybatis.crypto.CryptoUtils;
import com.yggdrasil.labs.test.base.BaseUnitTest;

/**
 * Integer 加密 TypeHandler 测试
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
class IntegerCryptoTypeHandlerTest extends BaseUnitTest {

    private IntegerCryptoTypeHandler handler;
    private CryptoKeyProvider keyProvider;
    private String testKey;

    @Override
    @BeforeEach
    protected void setUp() {
        super.setUp();
        testKey = CryptoUtils.generateKey();
        keyProvider = () -> testKey;
        handler = new IntegerCryptoTypeHandler(keyProvider);
    }

    @Test
    void testSetNonNullParameter() throws Exception {
        java.sql.PreparedStatement ps = mock(java.sql.PreparedStatement.class);
        Integer value = 12345;

        handler.setNonNullParameter(ps, 1, value, null);

        verify(ps).setString(eq(1), anyString());
    }

    @Test
    void testGetNullableResult() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        String encrypted = CryptoUtils.encrypt("12345", testKey);

        when(rs.getString("column_name")).thenReturn(encrypted);

        Integer result = handler.getNullableResult(rs, "column_name");

        assertEquals(12345, result);
    }

    @Test
    void testGetNullableResultWithNull() throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("column_name")).thenReturn(null);

        Integer result = handler.getNullableResult(rs, "column_name");

        assertNull(result);
    }

    @Test
    void testToStringWithNull() {
        String result = handler.toString(null);
        assertEquals("", result);
    }

    @Test
    void testToStringWithValue() {
        String result = handler.toString(12345);
        assertEquals("12345", result);
    }

    @Test
    void testFromString() {
        Integer result = handler.fromString("12345");
        assertEquals(12345, result);
    }

    @Test
    void testFromStringWithNull() {
        Integer result = handler.fromString(null);
        assertNull(result);
    }

    @Test
    void testFromStringWithEmpty() {
        Integer result = handler.fromString("");
        assertNull(result);
    }

    @Test
    void testRoundTrip() throws Exception {
        Integer originalValue = 999999;

        // 加密存储
        String encrypted = CryptoUtils.encrypt(String.valueOf(originalValue), testKey);

        // 解密读取
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("column_name")).thenReturn(encrypted);

        Integer decrypted = handler.getNullableResult(rs, "column_name");
        assertEquals(originalValue, decrypted);
    }

    @Test
    void testGetNullableResultFromCallableStatement() throws Exception {
        java.sql.CallableStatement cs = mock(java.sql.CallableStatement.class);
        String encrypted = CryptoUtils.encrypt("12345", testKey);

        when(cs.getString(1)).thenReturn(encrypted);

        Integer result = handler.getNullableResult(cs, 1);

        assertEquals(12345, result);
    }

    @Test
    void constructorPaths_preserveV1ByDefaultAndAllowExplicitV2Write() throws Exception {
        CryptoKeyProvider provider = () -> testKey;
        IntegerCryptoTypeHandler v1Writer = new IntegerCryptoTypeHandler(provider, "orders");
        IntegerCryptoTypeHandler v2Writer = new IntegerCryptoTypeHandler(provider, "orders", true);
        java.sql.PreparedStatement statement = mock(java.sql.PreparedStatement.class);
        v1Writer.setNonNullParameter(statement, 1, 42, null);
        v2Writer.setNonNullParameter(statement, 2, 42, null);
        assertLegacyAndV2Ciphertext(statement);
    }

    @Test
    void decryptParseFailureDoesNotLeakDecryptedPlaintextInExceptionChain() throws Exception {
        String sensitivePlaintext = "13800138000-secret";
        String encrypted = CryptoUtils.encrypt(sensitivePlaintext, testKey);
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("column_name")).thenReturn(encrypted);

        com.yggdrasil.labs.common.exception.SystemException thrown =
                assertThrows(
                        com.yggdrasil.labs.common.exception.SystemException.class,
                        () -> handler.getNullableResult(rs, "column_name"));
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            if (current.getMessage() != null) {
                assertFalse(current.getMessage().contains(sensitivePlaintext));
            }
            for (Throwable suppressed : current.getSuppressed()) {
                if (suppressed.getMessage() != null) {
                    assertFalse(suppressed.getMessage().contains(sensitivePlaintext));
                }
            }
        }
    }
}
