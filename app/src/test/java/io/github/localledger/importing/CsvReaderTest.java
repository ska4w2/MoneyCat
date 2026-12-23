package io.github.localledger.importing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.IOException;
import java.io.StringReader;
import java.util.List;

public class CsvReaderTest {
    @Test
    public void handlesQuotesCommasAndNewlines() throws Exception {
        String csv = "\ufeff名称,金额,备注\r\n"
                + "\"全家,便利店\",12.50,\"第一行\n第二行\"\r\n"
                + "简单,3.00,\"含\"\"引号\"\"\"\r\n";
        List<List<String>> rows = CsvReader.read(new StringReader(csv));
        assertEquals(3, rows.size());
        assertEquals("名称", rows.get(0).get(0));
        assertEquals("全家,便利店", rows.get(1).get(0));
        assertEquals("12.50", rows.get(1).get(1));
        assertEquals("第一行\n第二行", rows.get(1).get(2));
        assertEquals("含\"引号\"", rows.get(2).get(2));
    }

    @Test
    public void skipsBlankRows() throws Exception {
        List<List<String>> rows = CsvReader.read(new StringReader("a,b\n\n,\nc,d\n"));
        assertEquals(2, rows.size());
        assertEquals("c", rows.get(1).get(0));
    }

    @Test
    public void rejectsUnclosedQuote() throws Exception {
        try {
            CsvReader.read(new StringReader("a,\"b\n"));
            fail("expected IOException");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("未闭合"));
        }
    }
}
