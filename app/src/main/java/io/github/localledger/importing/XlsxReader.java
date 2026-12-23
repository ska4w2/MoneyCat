package io.github.localledger.importing;

import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;

/**
 * 无第三方依赖的 XLSX 读取器，只读取第一个工作表。
 *
 * <p>微信官方账单是 xlsx；文件本质是 zip + XML。这里不引入 Apache POI，
 * 避免 APK 增加数 MB，同时兼容常见 xlsx 的共享字符串、内联字符串、
 * 稀疏单元格、Excel 日期序列号和 1904 日期系统。</p>
 */
public final class XlsxReader {
    private static final int MAX_ENTRY_BYTES = 32 * 1024 * 1024;
    private static final int MAX_TOTAL_BYTES = 64 * 1024 * 1024;
    private static final int MAX_COLUMNS = 200;
    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US);

    private XlsxReader() {
    }

    public static List<List<String>> read(byte[] data, int maxRows) throws IOException {
        if (data == null || data.length < 4
                || data[0] != 'P' || data[1] != 'K') {
            throw new IOException("不是有效的 XLSX 文件");
        }
        Map<String, byte[]> entries = unzip(data);
        WorkbookInfo workbook = readWorkbook(entries);
        byte[] sheet = entries.get(workbook.sheetPath);
        if (sheet == null) {
            sheet = entries.get("xl/worksheets/sheet1.xml");
        }
        if (sheet == null) {
            throw new IOException("XLSX 中没有找到工作表");
        }
        List<String> shared = readSharedStrings(entries.get("xl/sharedStrings.xml"));
        List<Boolean> dateStyles = readDateStyles(entries.get("xl/styles.xml"));
        return readSheet(sheet, shared, dateStyles, workbook.date1904, maxRows);
    }

    private static Map<String, byte[]> unzip(byte[] data) throws IOException {
        Map<String, byte[]> entries = new HashMap<>();
        int total = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName().replace('\\', '/');
                if (!needed(name)) continue;
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                    if (output.size() > MAX_ENTRY_BYTES) {
                        throw new IOException("XLSX 内部文件过大，已拒绝导入");
                    }
                }
                total += output.size();
                if (total > MAX_TOTAL_BYTES) {
                    throw new IOException("XLSX 解压后过大，已拒绝导入");
                }
                entries.put(name, output.toByteArray());
            }
        }
        if (entries.isEmpty()) throw new IOException("XLSX 为空或格式不受支持");
        return entries;
    }

    private static boolean needed(String name) {
        return "xl/workbook.xml".equals(name)
                || "xl/_rels/workbook.xml.rels".equals(name)
                || "xl/sharedStrings.xml".equals(name)
                || "xl/styles.xml".equals(name)
                || name.startsWith("xl/worksheets/sheet");
    }

    private static WorkbookInfo readWorkbook(Map<String, byte[]> entries) throws IOException {
        WorkbookInfo info = new WorkbookInfo();
        byte[] workbook = entries.get("xl/workbook.xml");
        if (workbook == null) {
            info.sheetPath = "xl/worksheets/sheet1.xml";
            return info;
        }
        final String[] relId = {null};
        final boolean[] date1904 = {false};
        parse(workbook, new DefaultHandler() {
            @Override
            public void startElement(String uri, String localName, String qName,
                                     Attributes attributes) {
                String name = local(localName, qName);
                if ("workbook".equals(name)) {
                    String value = attributes.getValue("date1904");
                    date1904[0] = "1".equals(value) || "true".equalsIgnoreCase(value);
                } else if ("sheet".equals(name) && relId[0] == null) {
                    for (int i = 0; i < attributes.getLength(); i++) {
                        if ("id".equals(attributes.getLocalName(i))
                                && attributes.getURI(i) != null
                                && attributes.getURI(i).contains("relationships")) {
                            relId[0] = attributes.getValue(i);
                            break;
                        }
                    }
                    if (relId[0] == null) relId[0] = attributes.getValue("r:id");
                }
            }
        });
        info.date1904 = date1904[0];

        String target = null;
        byte[] rels = entries.get("xl/_rels/workbook.xml.rels");
        if (rels != null && relId[0] != null) {
            final String wanted = relId[0];
            final String[] found = {null};
            parse(rels, new DefaultHandler() {
                @Override
                public void startElement(String uri, String localName, String qName,
                                         Attributes attributes) {
                    if (!"Relationship".equals(local(localName, qName))) return;
                    if (wanted.equals(attributes.getValue("Id"))) {
                        found[0] = attributes.getValue("Target");
                    }
                }
            });
            target = found[0];
        }
        if (target == null || target.isEmpty()) {
            info.sheetPath = "xl/worksheets/sheet1.xml";
        } else {
            String path = target.replace('\\', '/');
            while (path.startsWith("/")) path = path.substring(1);
            if (!path.startsWith("xl/")) path = "xl/" + path;
            info.sheetPath = path;
        }
        return info;
    }

    private static List<String> readSharedStrings(byte[] xml) throws IOException {
        List<String> values = new ArrayList<>();
        if (xml == null) return values;
        final StringBuilder current = new StringBuilder();
        final boolean[] inItem = {false};
        final boolean[] inText = {false};
        parse(xml, new DefaultHandler() {
            @Override
            public void startElement(String uri, String localName, String qName,
                                     Attributes attributes) {
                String name = local(localName, qName);
                if ("si".equals(name)) {
                    inItem[0] = true;
                    inText[0] = false;
                    current.setLength(0);
                } else if ("t".equals(name) && inItem[0]) {
                    inText[0] = true;
                }
            }

            @Override
            public void characters(char[] ch, int start, int length) {
                if (inText[0]) current.append(ch, start, length);
            }

            @Override
            public void endElement(String uri, String localName, String qName) {
                String name = local(localName, qName);
                if ("t".equals(name)) {
                    inText[0] = false;
                } else if ("si".equals(name)) {
                    values.add(current.toString());
                    current.setLength(0);
                    inItem[0] = false;
                    inText[0] = false;
                }
            }
        });
        return values;
    }

    private static List<Boolean> readDateStyles(byte[] xml) throws IOException {
        final List<Boolean> result = new ArrayList<>();
        if (xml == null) return result;
        final Map<Integer, String> custom = new HashMap<>();
        final List<Integer> xfFormatIds = new ArrayList<>();
        final boolean[] inCellXfs = {false};
        parse(xml, new DefaultHandler() {
            @Override
            public void startElement(String uri, String localName, String qName,
                                     Attributes attributes) {
                String name = local(localName, qName);
                if ("numFmt".equals(name)) {
                    Integer id = integer(attributes.getValue("numFmtId"));
                    if (id != null) custom.put(id, attributes.getValue("formatCode"));
                } else if ("cellXfs".equals(name)) {
                    inCellXfs[0] = true;
                } else if ("xf".equals(name) && inCellXfs[0]) {
                    Integer id = integer(attributes.getValue("numFmtId"));
                    xfFormatIds.add(id == null ? 0 : id);
                }
            }

            @Override
            public void endElement(String uri, String localName, String qName) {
                if ("cellXfs".equals(local(localName, qName))) inCellXfs[0] = false;
            }
        });
        for (Integer id : xfFormatIds) {
            result.add(isDateFormat(id, custom.get(id)));
        }
        return result;
    }

    private static boolean isDateFormat(int id, String customFormat) {
        if ((id >= 14 && id <= 22) || (id >= 27 && id <= 36)
                || (id >= 45 && id <= 47) || (id >= 50 && id <= 58)) {
            return true;
        }
        if (customFormat == null) return false;
        String normalized = customFormat.toLowerCase(Locale.ROOT)
                .replaceAll("\"[^\"]*\"", "")
                .replaceAll("\\[[^\\]]*\\]", "");
        return (normalized.contains("y") || normalized.contains("d"))
                && (normalized.contains("m") || normalized.contains("h"));
    }

    private static List<List<String>> readSheet(byte[] xml, final List<String> shared,
                                                final List<Boolean> dateStyles,
                                                final boolean date1904,
                                                final int maxRows) throws IOException {
        final List<List<String>> rows = new ArrayList<>();
        final List<String> active = new ArrayList<>();
        final int[] currentColumn = {0};
        final String[] cellType = {null};
        final int[] cellStyle = {-1};
        final StringBuilder value = new StringBuilder();
        final StringBuilder inline = new StringBuilder();
        final boolean[] inValue = {false};
        final boolean[] inInline = {false};
        final boolean[] inText = {false};

        parse(xml, new DefaultHandler() {
            @Override
            public void startElement(String uri, String localName, String qName,
                                     Attributes attributes) {
                String name = local(localName, qName);
                if ("row".equals(name)) {
                    active.clear();
                    currentColumn[0] = 0;
                } else if ("c".equals(name)) {
                    String ref = attributes.getValue("r");
                    currentColumn[0] = ref == null ? currentColumn[0] : columnIndex(ref);
                    cellType[0] = attributes.getValue("t");
                    Integer style = integer(attributes.getValue("s"));
                    cellStyle[0] = style == null ? -1 : style;
                    value.setLength(0);
                    inline.setLength(0);
                    inValue[0] = false;
                    inInline[0] = false;
                    inText[0] = false;
                } else if ("v".equals(name)) {
                    inValue[0] = true;
                } else if ("is".equals(name)) {
                    inInline[0] = true;
                } else if ("t".equals(name) && inInline[0]) {
                    inText[0] = true;
                }
            }

            @Override
            public void characters(char[] ch, int start, int length) {
                if (inValue[0]) value.append(ch, start, length);
                if (inText[0]) inline.append(ch, start, length);
            }

            @Override
            public void endElement(String uri, String localName, String qName)
                    throws SAXException {
                String name = local(localName, qName);
                if ("v".equals(name)) {
                    inValue[0] = false;
                } else if ("t".equals(name)) {
                    inText[0] = false;
                } else if ("is".equals(name)) {
                    inInline[0] = false;
                } else if ("c".equals(name)) {
                    while (active.size() <= currentColumn[0]) active.add("");
                    active.set(currentColumn[0], cellText(value.toString(), inline.toString(),
                            cellType[0], cellStyle[0], shared, dateStyles, date1904));
                } else if ("row".equals(name)) {
                    if (!allEmpty(active)) {
                        rows.add(new ArrayList<>(active));
                        if (rows.size() > maxRows + 60) {
                            throw new SAXException("XLSX 超过 " + maxRows + " 行，已拒绝导入");
                        }
                    }
                }
            }
        });
        return rows;
    }

    private static String cellText(String value, String inline, String type, int style,
                                   List<String> shared, List<Boolean> dateStyles,
                                   boolean date1904) {
        String text;
        if ("s".equals(type)) {
            try {
                int index = Integer.parseInt(value.trim());
                text = index >= 0 && index < shared.size() ? shared.get(index) : "";
            } catch (NumberFormatException ex) {
                text = "";
            }
        } else if ("inlineStr".equals(type)) {
            text = inline;
        } else {
            text = value;
        }
        if (text == null) return "";
        text = text.trim();
        if (isNumeric(text) && style >= 0 && style < dateStyles.size()
                && Boolean.TRUE.equals(dateStyles.get(style))) {
            try {
                return excelDate(Double.parseDouble(text), date1904);
            } catch (RuntimeException ignored) {
                return text;
            }
        }
        if (isNumeric(text)) {
            try {
                return new BigDecimal(text).stripTrailingZeros().toPlainString();
            } catch (NumberFormatException ignored) {
                return text;
            }
        }
        return text;
    }

    private static String excelDate(double serial, boolean date1904) {
        LocalDate epoch = date1904 ? LocalDate.of(1904, 1, 1) : LocalDate.of(1899, 12, 30);
        long whole = (long) Math.floor(serial);
        double fraction = serial - whole;
        long seconds = Math.round(fraction * 86400d);
        LocalDateTime dateTime = epoch.plusDays(whole).atStartOfDay().plusSeconds(seconds);
        return dateTime.format(DATE_TIME);
    }

    private static int columnIndex(String ref) {
        int value = 0;
        for (int i = 0; i < ref.length(); i++) {
            char ch = Character.toUpperCase(ref.charAt(i));
            if (ch < 'A' || ch > 'Z') break;
            value = value * 26 + (ch - 'A' + 1);
        }
        return Math.max(0, Math.min(MAX_COLUMNS - 1, value - 1));
    }

    private static boolean allEmpty(List<String> row) {
        for (String value : row) if (value != null && !value.isEmpty()) return false;
        return true;
    }

    private static boolean isNumeric(String value) {
        try {
            Double.parseDouble(value);
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static Integer integer(String value) {
        if (value == null || value.isEmpty()) return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String local(String localName, String qName) {
        if (localName != null && !localName.isEmpty()) return localName;
        int colon = qName == null ? -1 : qName.indexOf(':');
        return colon >= 0 ? qName.substring(colon + 1) : qName;
    }

    private static void parse(byte[] xml, DefaultHandler handler) throws IOException {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            trySetFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true);
            trySetFeature(factory, "http://xml.org/sax/features/external-general-entities", false);
            trySetFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false);
            trySetFeature(factory, "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.newSAXParser().parse(new ByteArrayInputStream(xml), handler);
        } catch (ParserConfigurationException | SAXException ex) {
            throw new IOException("XLSX XML 解析失败：" + ex.getMessage(), ex);
        } catch (IOException ex) {
            throw ex;
        }
    }

    private static void trySetFeature(SAXParserFactory factory, String name, boolean value) {
        try {
            factory.setFeature(name, value);
        } catch (Exception ignored) {
            // Android 不同 XML 实现支持的特性不同；不影响读取普通 xlsx。
        }
    }

    private static final class WorkbookInfo {
        String sheetPath = "xl/worksheets/sheet1.xml";
        boolean date1904;
    }
}
