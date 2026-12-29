package com.yggdrasil.labs.log.converter;

/** 识别空值敏感字段后的换行边界及相邻敏感键名，防止吞噬后续敏感字段键名导致明文泄露。 */
final class NextSensitiveKeyDetector {

    private NextSensitiveKeyDetector() {
        // 工具类，禁止实例化
    }

    static int findSeparatorAfterKey(String message, int start) {
        int cursor = start;
        if (cursor < message.length() && KeyValueMasker.isQuote(message.charAt(cursor))) {
            cursor++;
        }
        while (cursor < message.length() && Character.isWhitespace(message.charAt(cursor))) {
            cursor++;
        }
        if (cursor >= message.length()) {
            return -1;
        }
        char separator = message.charAt(cursor);
        return separator == '=' || separator == ':' ? cursor : -1;
    }

    static int skipToValueStartOnSameLine(String message, int start) {
        int cursor = start;
        while (cursor < message.length() && Character.isWhitespace(message.charAt(cursor))) {
            char whitespace = message.charAt(cursor);
            if (whitespace == '\n' || whitespace == '\r') {
                return -1;
            }
            cursor++;
        }
        return cursor;
    }

    /** 当分隔符与候选片段之间存在空白时，识别候选片段实为下一个敏感键值对键名。 */
    static boolean looksLikeNextKeyValueField(
            String message,
            int valueStart,
            int valueEnd,
            KeyValueMasker.FieldNameIndex fieldNames) {
        int nextNonSpace = skipHorizontalWhitespace(message, valueEnd);
        if (isKeySeparatorAt(message, nextNonSpace)
                && hasFollowingValueAfterSeparator(message, nextNonSpace + 1)) {
            int keyEnd = KeyValueMasker.fieldNameEnd(message, valueStart, nextNonSpace);
            return hasSensitiveFieldNameEndingAt(message, valueStart, keyEnd, fieldNames);
        }
        if (KeyValueMasker.isQuote(message.charAt(valueStart)) || valueEnd - valueStart < 2) {
            return false;
        }
        if (endsWithKeySeparator(message, valueEnd)
                && hasFollowingValueAfterSeparator(message, valueEnd)) {
            int keyEnd = KeyValueMasker.fieldNameEnd(message, valueStart, valueEnd - 1);
            return hasSensitiveFieldNameEndingAt(message, valueStart, keyEnd, fieldNames);
        }
        return false;
    }

    private static boolean isKeySeparatorAt(String message, int index) {
        if (index >= message.length()) {
            return false;
        }
        char ch = message.charAt(index);
        return ch == '=' || ch == ':';
    }

    private static boolean endsWithKeySeparator(String message, int valueEnd) {
        char last = message.charAt(valueEnd - 1);
        return last == ':' || (last == '=' && message.charAt(valueEnd - 2) != '=');
    }

    private static boolean hasSensitiveFieldNameEndingAt(
            String message, int minStart, int keyEnd, KeyValueMasker.FieldNameIndex fieldNames) {
        for (int start = Math.max(minStart, keyEnd - fieldNames.maxLength());
                start < keyEnd;
                start++) {
            String fieldName = KeyValueMasker.matchingFieldName(message, start, fieldNames);
            if (fieldName != null && start + fieldName.length() == keyEnd) {
                return true;
            }
        }
        return false;
    }

    private static int skipHorizontalWhitespace(String message, int start) {
        int cursor = start;
        while (cursor < message.length()) {
            char current = message.charAt(cursor);
            if (current != ' ' && current != '\t') {
                break;
            }
            cursor++;
        }
        return cursor;
    }

    private static boolean hasFollowingValueAfterSeparator(String message, int start) {
        int next = skipHorizontalWhitespace(message, start);
        if (next >= message.length()) {
            return false;
        }
        char nextChar = message.charAt(next);
        return nextChar != '\n'
                && nextChar != '\r'
                && nextChar != ','
                && nextChar != '}'
                && nextChar != ']';
    }
}
