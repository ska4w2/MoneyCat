package io.github.localledger.importing;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/**
 * 小型 RFC4180 风格 CSV 读取器：支持引号、引号内逗号/换行、双引号转义、BOM。
 * 不引入第三方依赖；20,000 行上限由调用方控制。
 */
public final class CsvReader {
    private CsvReader() {
    }

    public static List<List<String>> read(Reader reader) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        int pending = -1;

        while (true) {
            int ch = pending != -1 ? pending : reader.read();
            pending = -1;
            if (ch == -1) break;
            char c = (char) ch;

            if (inQuotes) {
                if (c == '"') {
                    int next = reader.read();
                    if (next == '"') {
                        field.append('"');
                    } else {
                        inQuotes = false;
                        pending = next;
                    }
                } else {
                    field.append(c);
                }
                continue;
            }

            if (c == '"' && field.length() == 0) {
                inQuotes = true;
            } else if (c == ',') {
                row.add(stripBom(field.toString()));
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                row.add(stripBom(field.toString()));
                field.setLength(0);
                if (!isEmptyRow(row)) rows.add(new ArrayList<>(row));
                row.clear();
            } else {
                field.append(c);
            }
        }
        if (inQuotes) throw new IOException("CSV 引号未闭合");
        if (field.length() > 0 || !row.isEmpty()) {
            row.add(stripBom(field.toString()));
            if (!isEmptyRow(row)) rows.add(row);
        }
        return rows;
    }

    private static boolean isEmptyRow(List<String> row) {
        for (String value : row) {
            if (value != null && !value.trim().isEmpty()) return false;
        }
        return true;
    }

    private static String stripBom(String value) {
        if (value != null && !value.isEmpty() && value.charAt(0) == '\ufeff') {
            return value.substring(1);
        }
        return value;
    }
}
