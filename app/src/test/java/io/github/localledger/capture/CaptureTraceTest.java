package io.github.localledger.capture;

import static org.junit.Assert.assertEquals;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class CaptureTraceTest {
    @Test
    public void appendBoundedKeepsNewestEntries() throws Exception {
        JSONArray entries = new JSONArray();
        for (int i = 0; i < 5; i++) {
            entries = CaptureTrace.appendBounded(entries,
                    new JSONObject().put("stage", "S" + i), 3);
        }
        assertEquals(3, entries.length());
        assertEquals("S2", entries.getJSONObject(0).getString("stage"));
        assertEquals("S3", entries.getJSONObject(1).getString("stage"));
        assertEquals("S4", entries.getJSONObject(2).getString("stage"));
    }

    @Test
    public void totalsCountRepeatedEvents() throws Exception {
        JSONArray entries = new JSONArray()
                .put(new JSONObject().put("stage", "ACCESSIBILITY_EVENT").put("repeat", 3))
                .put(new JSONObject().put("stage", "PAGE_NOT_DETECTED"))
                .put(new JSONObject().put("stage", "ACCESSIBILITY_EVENT"));
        JSONObject totals = CaptureTrace.totals(entries);
        assertEquals(4, totals.getInt("ACCESSIBILITY_EVENT"));
        assertEquals(1, totals.getInt("PAGE_NOT_DETECTED"));
    }

    @Test
    public void packageAliasesAvoidRawTargetNamesInTrace() {
        assertEquals("wx", CaptureTrace.packageAlias("com.tencent.mm"));
        assertEquals("ali", CaptureTrace.packageAlias("com.eg.android.AlipayGphone"));
        assertEquals("com.example.bank", CaptureTrace.packageAlias("com.example.bank"));
    }

    @Test
    public void selfCheckReportsSystemOff() {
        assertEquals(CaptureStatus.SelfCheckResult.SYSTEM_OFF,
                CaptureStatus.classifySelfCheck(false, 100, 0, 200, 300));
    }

    @Test
    public void selfCheckNeedsEventAfterStart() {
        assertEquals(CaptureStatus.SelfCheckResult.EVENT_RECEIVED,
                CaptureStatus.classifySelfCheck(true, 100, 0, 200, 300));
        assertEquals(CaptureStatus.SelfCheckResult.NO_EVENT,
                CaptureStatus.classifySelfCheck(true, 100, 0, 200, 150));
    }

    @Test
    public void selfCheckDistinguishesDisconnectedService() {
        assertEquals(CaptureStatus.SelfCheckResult.NOT_CONNECTED,
                CaptureStatus.classifySelfCheck(true, 100, 150, 200, 0));
        assertEquals(CaptureStatus.SelfCheckResult.NOT_CONNECTED,
                CaptureStatus.classifySelfCheck(true, 0, 0, 200, 0));
        assertEquals(CaptureStatus.SelfCheckResult.NO_EVENT,
                CaptureStatus.classifySelfCheck(true, 300, 200, 200, 0));
    }
}
