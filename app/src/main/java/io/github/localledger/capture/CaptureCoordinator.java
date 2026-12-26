package io.github.localledger.capture;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.ColorSpace;
import android.hardware.HardwareBuffer;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.localledger.LedgerApp;
import io.github.localledger.config.AppConfig;
import io.github.localledger.data.LedgerStore;
import io.github.localledger.model.CaptureChannel;
import io.github.localledger.model.ChannelStatus;
import io.github.localledger.model.ParsedFields;
import io.github.localledger.model.PendingReason;
import io.github.localledger.model.SourceSnapshot;
import io.github.localledger.model.Transaction;
import io.github.localledger.model.TransactionType;
import io.github.localledger.ocr.OcrEngine;
import io.github.localledger.ocr.OcrMerchantExtractor;
import io.github.localledger.util.Sanitizer;
import io.github.localledger.util.TargetApps;

/**
 * 目标 App 前台事件 -> 去抖 -> 主窗口读取 -> 严格结果页门控 -> 稳定复核 -> 记账。
 *
 * <p>OCR 只服务于已经通过门控且缺少商户/金额的真实结果页，或同一窗口上的通知补全。
 * 截图是单次的，每次回调都必须重新验证它仍然属于同一包、同一主窗口、同一采集代次。</p>
 */
public final class CaptureCoordinator {
    private static final String TAG = "CaptureCoordinator";
    private static final long DEBOUNCE_MS = 250L;
    private static final long STABILITY_MS = 220L;
    private static final long STABILITY_RETRY_MS = 180L;
    private static final long EMPTY_OCR_CONFIRM_MS = 260L;

    private final AccessibilityService service;
    private final CaptureState captureState;
    private final OcrEngine ocr;
    private final CapturePipeline pipeline;
    private final LedgerStore store;
    private final CaptureTrace trace;
    private final PageSignalDetector detector = new PageSignalDetector();
    private final PaymentTextParser parser = new PaymentTextParser();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService screenshotExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService ocrExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean ocrInFlight = new AtomicBoolean(false);

    private volatile String currentPackage = "";
    private volatile String currentClass = "";
    private volatile String currentActivityClass = "";
    private volatile String sessionId = "";
    private volatile long sessionStartedAt;
    private volatile long eventAt;
    private volatile long generation;
    private volatile int currentWindowId = -1;
    private volatile boolean accessibilityRecorded;
    private volatile boolean ocrTriggered;
    private volatile boolean currentPageIsPayment;
    private boolean chatPage;

    private String pendingClass = "";
    private String pendingText = "";
    private int pendingEventType;
    private long pendingEventTime;
    private boolean forceNewSession;
    private String pendingActivityCandidate = "";
    private int pendingActivityWindowId = -1;
    private AccessibilityNodeInfo pendingSourceRoot;
    private volatile Transaction sessionTransaction;
    private Confirmation pendingConfirmation;
    private int stabilityRetries;
    private String paymentEvidencePackage = "";
    private String paymentEvidenceClass = "";
    private long paymentEvidenceAt;
    private EmptyOcrCandidate pendingEmptyOcr;

    private final Runnable debounceTask = this::processPending;
    private final Runnable confirmationTask = this::confirmStable;
    private final Runnable emptyOcrTask = this::confirmEmptyOcr;

    public CaptureCoordinator(AccessibilityService service, LedgerStore store,
                              CaptureState captureState, OcrEngine ocr) {
        this.service = service;
        this.store = store;
        this.captureState = captureState;
        this.ocr = ocr;
        this.pipeline = new CapturePipeline(store,
                new io.github.localledger.notify.TransactionNotifier(service));
        this.trace = LedgerApp.get(service).captureTrace();
    }

    /** 旧调用兼容；真实采集服务会同时传入 windowId 与 event.getSource()。 */
    public void onAccessibilityEvent(String packageName, String className, String text,
                                     int eventType, long eventTime) {
        onAccessibilityEvent(packageName, className, text, eventType, eventTime, -1, null);
    }

    /**
     * sourceRoot 的所有权转交给本协调器：新事件会替换并 recycle 旧的，shutdown 也负责释放。
     * 该节点只作为窗口清单的补充，不依赖它长期有效。
     */
    public void onAccessibilityEvent(String packageName, String className, String text,
                                     int eventType, long eventTime, int windowId,
                                     AccessibilityNodeInfo sourceRoot) {
        if (packageName == null || !TargetApps.isTarget(packageName)) {
            recycle(sourceRoot);
            return;
        }
        String safeClass = className == null ? "" : className;
        long now = System.currentTimeMillis();
        if (!packageName.equals(currentPackage)) {
            resetForNewPackage(packageName);
        }
        if (CapturePolicy.isChatActivity(safeClass, null)) {
            trace.recordIfCollecting("CHAT_ACTIVITY_FILTERED", packageName, safeClass, "chat_activity");
            beginChatPage(packageName, safeClass, now);
            recycle(sourceRoot);
            return;
        }
        if (chatPage) {
            boolean leavingChat = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    && looksLikeActivityClass(safeClass)
                    && !CapturePolicy.isChatActivity(safeClass, null);
            if (!leavingChat) {
                trace.recordIfCollecting("CHAT_ACTIVITY_FILTERED", packageName, safeClass,
                        "chat_page_in_progress");
                recycle(sourceRoot);
                return;
            }
            chatPage = false;
        }
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && CapturePolicy.isPaymentWindowEvidence(packageName, safeClass)) {
            paymentEvidencePackage = packageName;
            paymentEvidenceClass = safeClass;
            paymentEvidenceAt = now;
            trace.recordIfCollecting("PAYMENT_WINDOW_EVIDENCE", packageName, safeClass,
                    "window_id=" + windowId);
        }
        replacePendingSourceRoot(sourceRoot);
        if (looksLikeActivityClass(safeClass)) {
            pendingActivityCandidate = safeClass;
            pendingActivityWindowId = windowId > 0 ? windowId : -1;
        }
        currentClass = safeClass.isEmpty() ? currentClass : safeClass;
        eventAt = eventTime > 0 ? eventTime : now;
        pendingClass = safeClass;
        pendingText = text == null ? "" : text;
        pendingEventType = eventType;
        pendingEventTime = eventAt;
        main.removeCallbacks(debounceTask);
        main.postDelayed(debounceTask, DEBOUNCE_MS);
    }

    private void resetForNewPackage(String packageName) {
        main.removeCallbacks(debounceTask);
        main.removeCallbacks(confirmationTask);
        pendingConfirmation = null;
        clearPendingSource();
        currentPackage = packageName;
        currentActivityClass = "";
        currentWindowId = -1;
        currentClass = "";
        pendingClass = "";
        pendingText = "";
        pendingActivityCandidate = "";
        pendingActivityWindowId = -1;
        clearEmptyOcrCandidate();
        paymentEvidencePackage = "";
        paymentEvidenceClass = "";
        paymentEvidenceAt = 0L;
        forceNewSession = true;
        chatPage = false;
        accessibilityRecorded = false;
        ocrTriggered = false;
        currentPageIsPayment = false;
        sessionId = "";
        sessionTransaction = null;
        generation++;
    }

    private void beginChatPage(String packageName, String className, long now) {
        main.removeCallbacks(debounceTask);
        main.removeCallbacks(confirmationTask);
        pendingConfirmation = null;
        clearPendingSource();
        chatPage = true;
        currentPackage = packageName;
        currentClass = className;
        if (looksLikeActivityClass(className)) currentActivityClass = className;
        currentWindowId = -1;
        pendingClass = "";
        pendingText = "";
        pendingActivityCandidate = "";
        pendingActivityWindowId = -1;
        clearEmptyOcrCandidate();
        paymentEvidencePackage = "";
        paymentEvidenceClass = "";
        paymentEvidenceAt = 0L;
        accessibilityRecorded = false;
        ocrTriggered = false;
        currentPageIsPayment = false;
        sessionId = "";
        sessionTransaction = null;
        generation++;
        forceNewSession = true;
        eventAt = now;
    }

    private void replacePendingSourceRoot(AccessibilityNodeInfo next) {
        if (pendingSourceRoot == next) return;
        recycle(pendingSourceRoot);
        pendingSourceRoot = next;
    }

    private void clearPendingSource() {
        recycle(pendingSourceRoot);
        pendingSourceRoot = null;
    }

    private static void recycle(AccessibilityNodeInfo node) {
        if (node == null) return;
        try {
            node.recycle();
        } catch (Exception ignored) {
            // API 33+ recycle 为 no-op。
        }
    }

    /**
     * 真实 Activity 类才允许作为页面类；FrameLayout/TextView 等控件的 WINDOW_STATE_CHANGED
     * 不能覆盖当前 Activity。最终是否采用还要主窗口 ID 与事件来源窗口一致。
     */
    static boolean looksLikeActivityClass(String className) {
        if (className == null || className.isEmpty()) return false;
        if (className.startsWith("android.widget.") || className.startsWith("android.view.")
                || className.startsWith("android.app.") || className.startsWith("androidx.")) {
            return false;
        }
        return className.indexOf('.') > 0;
    }

    private void processPending() {
        if (chatPage || currentPackage.isEmpty()) {
            trace.recordIfCollecting("PROCESS_SKIPPED", currentPackage, currentClass,
                    chatPage ? "chat_page" : "empty_package");
            clearPendingSource();
            return;
        }
        pendingConfirmation = null;
        main.removeCallbacks(confirmationTask);
        final String eventClassName = pendingClass;
        final String eventText = pendingText;
        final String eventPackage = currentPackage;
        WindowSurvey survey = NodeSnapshotter.captureWindows(service, eventPackage,
                eventClassName, eventText, currentActivityClass, pendingSourceRoot);
        String activity = resolveActivity(survey);
        applyWindowAndSession(survey, activity, pendingEventType);
        PageSnapshot snapshot = survey.primary;
        if (snapshot == null || !eventPackage.equals(currentPackage)) {
            traceSurvey("WINDOW_UNAVAILABLE", eventPackage, activity, survey,
                    "target_foreground=" + survey.targetForeground + ";" + survey.reason);
            currentPageIsPayment = false;
            clearPendingSource();
            return;
        }
        traceSurvey("SNAPSHOT", eventPackage, activity, survey,
                snapshot.empty() ? "empty_text" : "captured");
        PageSignal signal = detector.detect(snapshot, activity);
        if (!signal.detected) {
            traceNotDetected(eventPackage, activity, snapshot, signal);
            currentPageIsPayment = false;
            stabilityRetries = 0;
            clearPendingSource();
            if (signal.emptyText) maybeScheduleEmptyOcr(eventPackage, activity, snapshot);
            return;
        }
        clearEmptyOcrCandidate();
        ParsedFields parsed = parser.parse(snapshot.allText(), signal, snapshot.capturedAtEpoch);
        traceParsed("PARSED", eventPackage, activity, snapshot, signal, parsed);
        if (CapturePolicy.shouldIgnoreSocialIncome(parsed.type,
                captureState.socialTransferIncomeEnabled())) {
            trace.recordIfCollecting("SOCIAL_INCOME_IGNORED", eventPackage, activity,
                    "social_income_off");
            currentPageIsPayment = false;
            clearPendingSource();
            return;
        }
        if (accessibilityRecorded || ocrTriggered) {
            currentPageIsPayment = true;
            clearPendingSource();
            return;
        }
        stabilityRetries = 0;
        pendingConfirmation = new Confirmation(eventPackage, activity, snapshot.windowId,
                generation, sessionId, parsed, eventClassName, eventText);
        trace.recordIfCollecting("STABILITY_WAIT", eventPackage, activity,
                "second_read_in_ms=" + STABILITY_MS);
        main.postDelayed(confirmationTask, STABILITY_MS);
    }

    /**
     * 只有事件来源窗口确实是主窗口时才采用 Activity 候选；旧 Activity 不能被浮层控件类覆盖。
     */
    private String resolveActivity(WindowSurvey survey) {
        String candidate = pendingActivityCandidate;
        if (!candidate.isEmpty() && survey.primary != null
                && (pendingActivityWindowId <= 0 || pendingActivityWindowId == survey.primary.windowId)) {
            return candidate;
        }
        return currentActivityClass;
    }

    private void applyWindowAndSession(WindowSurvey survey, String resolvedActivity, int eventType) {
        PageSnapshot primary = survey.primary;
        int windowId = primary == null ? -1 : primary.windowId;
        long now = System.currentTimeMillis();
        boolean activityChanged = !resolvedActivity.isEmpty()
                && !resolvedActivity.equals(currentActivityClass);
        boolean sameMainWindow = currentWindowId > 0 && windowId == currentWindowId;
        boolean repeatedWindowState = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && !pendingActivityCandidate.isEmpty()
                && pendingActivityCandidate.equals(resolvedActivity)
                && sameMainWindow && now - sessionStartedAt > 3000L;
        boolean newSession = forceNewSession || sessionId.isEmpty()
                || activityChanged || repeatedWindowState;
        if (newSession) {
            sessionId = (currentPackage.endsWith("mm") ? "wx" : "ali") + "-" + now;
            sessionStartedAt = now;
            accessibilityRecorded = false;
            ocrTriggered = false;
            currentPageIsPayment = false;
            sessionTransaction = null;
            generation++;
            stabilityRetries = 0;
            JSONObject extra = new JSONObject();
            try {
                extra.put("window_id", windowId);
                extra.put("activity_class", resolvedActivity);
                String why = forceNewSession || resolvedActivity.isEmpty() ? "new_package_or_resume"
                        : (activityChanged ? "activity_changed" : (repeatedWindowState
                        ? "window_state_same_activity" : "new_session"));
                extra.put("why", why);
            } catch (Exception ignored) {
                // 仅诊断。
            }
            trace.recordIfCollecting("SESSION_START", currentPackage, resolvedActivity,
                    "session_created", extra);
        }
        if (!resolvedActivity.isEmpty()) currentActivityClass = resolvedActivity;
        currentWindowId = windowId;
        forceNewSession = false;
        pendingActivityCandidate = "";
        pendingActivityWindowId = -1;
    }

    private void confirmStable() {
        Confirmation expected = pendingConfirmation;
        pendingConfirmation = null;
        if (expected == null) return;
        if (chatPage || currentPackage.isEmpty() || !expected.packageName.equals(currentPackage)
                || expected.generation != generation || !expected.sessionId.equals(sessionId)
                || expected.windowId != currentWindowId) {
            trace.recordIfCollecting("STABILITY_DISCARDED", currentPackage, currentActivityClass,
                    "capture_context_changed");
            return;
        }
        WindowSurvey survey = NodeSnapshotter.captureWindows(service, expected.packageName,
                expected.eventClassName, expected.eventText, expected.activityClass,
                pendingSourceRoot);
        PageSnapshot snapshot = survey.primary;
        if (snapshot == null || snapshot.windowId != expected.windowId
                || !expected.packageName.equals(currentPackage)
                || expected.generation != generation) {
            retryConfirmation(expected, null, null, survey, "window_changed_or_unavailable");
            return;
        }
        PageSignal signal = detector.detect(snapshot, expected.activityClass);
        if (!signal.detected) {
            retryConfirmation(expected, snapshot, null, survey, "second_read_not_detected:" + signal.reason);
            return;
        }
        ParsedFields parsed = parser.parse(snapshot.allText(), signal, snapshot.capturedAtEpoch);
        if (!sameCapture(expected, parsed)) {
            retryConfirmation(expected, snapshot, parsed, survey, "first_second_read_mismatch");
            return;
        }
        if (CapturePolicy.shouldIgnoreSocialIncome(parsed.type,
                captureState.socialTransferIncomeEnabled())) {
            trace.recordIfCollecting("SOCIAL_INCOME_IGNORED", expected.packageName,
                    expected.activityClass, "social_income_off");
            currentPageIsPayment = false;
            clearPendingSource();
            return;
        }
        traceParsed("PARSED_STABLE", expected.packageName, expected.activityClass, snapshot,
                signal, parsed);
        currentPageIsPayment = true;
        stabilityRetries = 0;
        ChannelStatus status = snapshot.empty()
                ? (snapshot.sensitiveEmptyCount > 0 ? ChannelStatus.SYSTEM_BLOCKED
                : ChannelStatus.EMPTY_TEXT) : ChannelStatus.SUCCESS;
        CaptureContext context = new CaptureContext(expected.packageName, expected.activityClass,
                expected.windowId, sessionId, generation, eventAt);
        SourceSnapshot source = source(context, CaptureChannel.ACCESSIBILITY, status, parsed,
                snapshot, signal, 0L, 0L, 0L, 0L);
        if (!accessibilityRecorded) {
            sessionTransaction = pipeline.recordAccessibility(parsed, signal, source);
            accessibilityRecorded = true;
            if (trace.isCollecting()) {
                JSONObject extra = new JSONObject();
                try {
                    extra.put("transaction_id", sessionTransaction == null ? 0L : sessionTransaction.id);
                    extra.put("pending", sessionTransaction != null
                            && sessionTransaction.status
                            != io.github.localledger.model.TransactionStatus.CONFIRMED);
                    extra.put("amount_present", parsed.amountCents != null);
                    extra.put("merchant_present", parsed.merchant != null
                            && !parsed.merchant.trim().isEmpty());
                } catch (Exception ignored) {
                    // 仅诊断。
                }
                trace.record("ACCESSIBILITY_RECORDED", expected.packageName, snapshot.className,
                        "stored", extra);
            }
        }
        if (!ocrTriggered && CapturePolicy.needsOcr(parsed)) {
            trace.recordIfCollecting("OCR_NEEDED", expected.packageName, expected.activityClass,
                    "merchant_or_amount_missing");
            triggerOcr(sessionTransaction, signal, snapshot,
                    sessionTransaction == null ? null : sessionTransaction.amountCents,
                    expected.activityClass);
        } else if (!ocrTriggered) {
            trace.recordIfCollecting("OCR_SKIPPED", expected.packageName, expected.activityClass,
                    "fields_complete");
        }
        clearPendingSource();
    }

    private void clearEmptyOcrCandidate() {
        main.removeCallbacks(emptyOcrTask);
        pendingEmptyOcr = null;
    }

    private void maybeScheduleEmptyOcr(String packageName, String activityClass, PageSnapshot snapshot) {
        if (chatPage || ocrTriggered || snapshot == null || !snapshot.empty()) return;
        long age = System.currentTimeMillis() - paymentEvidenceAt;
        if (!CapturePolicy.allowEmptyTextOcr(true, packageName, activityClass,
                paymentEvidencePackage, paymentEvidenceClass, age, ocrTriggered,
                CaptureStatus.screenshotCapable(service))) return;
        if (pendingEmptyOcr != null && pendingEmptyOcr.windowId == snapshot.windowId
                && pendingEmptyOcr.generation == generation
                && pendingEmptyOcr.sessionId.equals(sessionId)) return;
        EmptyOcrCandidate candidate = new EmptyOcrCandidate(packageName, activityClass,
                snapshot.windowId, generation, sessionId);
        pendingEmptyOcr = candidate;
        trace.recordIfCollecting("EMPTY_OCR_CANDIDATE", packageName, activityClass,
                "evidence_class=" + paymentEvidenceClass + ";evidence_age_ms=" + age
                        + ";window_id=" + snapshot.windowId);
        main.removeCallbacks(emptyOcrTask);
        main.postDelayed(emptyOcrTask, EMPTY_OCR_CONFIRM_MS);
    }

    /**
     * 空树候选的第二次读取。只有同一包、同一代次、同一窗口仍为空，且支付窗口证据还没
     * 过期时才启动一次截图+OCR；不把空文本直接当支付成功，也不写占位交易。
     */
    private void confirmEmptyOcr() {
        EmptyOcrCandidate candidate = pendingEmptyOcr;
        pendingEmptyOcr = null;
        if (candidate == null) return;
        long age = System.currentTimeMillis() - paymentEvidenceAt;
        if (chatPage || ocrTriggered || candidate.generation != generation
                || !candidate.sessionId.equals(sessionId) || !candidate.packageName.equals(currentPackage)
                || candidate.windowId != currentWindowId
                || !CapturePolicy.allowEmptyTextOcr(true, candidate.packageName, candidate.activityClass,
                paymentEvidencePackage, paymentEvidenceClass, age, ocrTriggered,
                CaptureStatus.screenshotCapable(service))) {
            trace.recordIfCollecting("EMPTY_OCR_DISCARDED", currentPackage, currentActivityClass,
                    "context_or_evidence_changed");
            return;
        }
        WindowSurvey survey = NodeSnapshotter.captureWindows(service, candidate.packageName,
                "", "", candidate.activityClass, null);
        PageSnapshot snapshot = survey.primary;
        if (snapshot == null || snapshot.windowId != candidate.windowId || !snapshot.empty()
                || !survey.targetForeground) {
            trace.recordIfCollecting("EMPTY_OCR_DISCARDED", candidate.packageName,
                    candidate.activityClass, "second_read_changed");
            return;
        }
        trace.recordIfCollecting("EMPTY_OCR_CONFIRMED", candidate.packageName,
                candidate.activityClass, "evidence_class=" + paymentEvidenceClass + ";window_id="
                        + candidate.windowId);
        if (!triggerOcr(null, null, snapshot, null, candidate.activityClass)) {
            trace.recordIfCollecting("EMPTY_OCR_DISCARDED", candidate.packageName,
                    candidate.activityClass, "ocr_not_started");
        }
    }

    private void retryConfirmation(Confirmation expected, PageSnapshot snapshot,
                                   ParsedFields parsed, WindowSurvey survey, String reason) {
        if (chatPage || !expected.packageName.equals(currentPackage)
                || expected.generation != generation || !expected.sessionId.equals(sessionId)) {
            trace.recordIfCollecting("STABILITY_DISCARDED", currentPackage, currentActivityClass,
                    reason);
            return;
        }
        stabilityRetries++;
        if (stabilityRetries > 2) {
            trace.recordIfCollecting("STABILITY_ABORTED", expected.packageName,
                    expected.activityClass, reason);
            currentPageIsPayment = false;
            clearPendingSource();
            return;
        }
        Confirmation next = expected;
        if (snapshot != null && parsed != null) {
            next = new Confirmation(expected.packageName, expected.activityClass,
                    expected.windowId, expected.generation, expected.sessionId, parsed,
                    expected.eventClassName, expected.eventText);
        }
        trace.recordIfCollecting("STABILITY_RETRY", expected.packageName, expected.activityClass,
                "attempt=" + stabilityRetries + ";" + reason);
        pendingConfirmation = next;
        main.postDelayed(confirmationTask, STABILITY_RETRY_MS);
    }

    private static boolean sameCapture(Confirmation expected, ParsedFields parsed) {
        if (parsed == null) return false;
        if (expected.type == null || expected.amountCents == null || parsed.type == null
                || parsed.amountCents == null) {
            return false;
        }
        if (expected.type != parsed.type) return false;
        if (!sameLong(expected.amountCents, parsed.amountCents)) return false;
        return merchantKey(expected.merchant).equals(merchantKey(parsed.merchant));
    }

    private static boolean sameLong(Long a, Long b) {
        if (a == null) return b == null;
        return a.equals(b);
    }

    private static String merchantKey(String merchant) {
        if (merchant == null || merchant.trim().isEmpty()) return "";
        return Sanitizer.normalizeMerchant(merchant);
    }

    private CaptureContext currentContext(String activityClass) {
        return new CaptureContext(currentPackage,
                activityClass == null ? currentActivityClass : activityClass,
                currentWindowId, sessionId, generation, eventAt);
    }

    /**
     * 通知监听器在通知缺商户/金额时调用：仅当同一个目标主窗口仍是已确认的结果页。
     * 不启动任何后台任务；截图与 OCR 仍是单次的。
     */
    public boolean captureForNotification(Transaction transaction, Long expectedCents) {
        if (transaction == null || ocrTriggered || !currentPageIsPayment) {
            trace.recordIfCollecting("NOTIFICATION_OCR_SKIPPED", currentPackage, currentClass,
                    ocrTriggered ? "ocr_already_triggered"
                            : (transaction == null ? "no_transaction" : "not_payment_page"));
            return false;
        }
        if (!TargetApps.isTarget(currentPackage)) {
            trace.recordIfCollecting("NOTIFICATION_OCR_SKIPPED", transaction.packageName, "",
                    "target_not_foreground");
            return false;
        }
        if (transaction.packageName != null && !transaction.packageName.equals(currentPackage)) {
            trace.recordIfCollecting("NOTIFICATION_OCR_SKIPPED", currentPackage, currentClass,
                    "package_mismatch");
            return false;
        }
        if (!isBlank(transaction.merchant) && transaction.amountCents != null) {
            trace.recordIfCollecting("NOTIFICATION_OCR_SKIPPED", currentPackage, currentClass,
                    "fields_complete");
            return false;
        }
        CaptureContext context = currentContext(currentActivityClass);
        if (!isStillOnCapture(context)) {
            trace.recordIfCollecting("NOTIFICATION_OCR_SKIPPED", currentPackage, currentActivityClass,
                    "window_no_longer_foreground");
            return false;
        }
        boolean accepted = triggerOcr(transaction, null, null, expectedCents, currentActivityClass);
        trace.recordIfCollecting("NOTIFICATION_OCR_COORDINATOR_" + (accepted ? "ACCEPTED" : "SKIPPED"),
                currentPackage, currentClass, "transaction=" + transaction.id);
        return accepted;
    }

    private boolean triggerOcr(Transaction transaction, PageSignal signal, PageSnapshot snapshot,
                               Long expectedCents, String activityClass) {
        if (!ocrInFlight.compareAndSet(false, true)) {
            trace.recordIfCollecting("OCR_SKIPPED_IN_FLIGHT", currentPackage, currentClass,
                    "another_ocr_running");
            return false;
        }
        CaptureContext context = currentContext(activityClass);
        if (context.windowId <= 0 || context.sessionId.isEmpty()) {
            trace.recordIfCollecting("OCR_SKIPPED", context.packageName, context.activityClass,
                    "no_verified_window");
            ocrInFlight.set(false);
            return false;
        }
        ocrTriggered = true;
        long triggerAt = SystemClock.elapsedRealtime();
        OcrJob job = new OcrJob(context, transaction, expectedCents, triggerAt);
        trace.recordIfCollecting("OCR_TRIGGERED", context.packageName, context.activityClass,
                (transaction == null ? "transaction_unknown" : "transaction=" + transaction.id)
                        + ";window_id=" + context.windowId);
        Debug.getMemoryInfo(job.baseline);
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor,
                    new AccessibilityService.TakeScreenshotCallback() {
                        @Override
                        public void onSuccess(AccessibilityService.ScreenshotResult result) {
                            freezeAndRecognize(job, result);
                        }

                        @Override
                        public void onFailure(int errorCode) {
                            onScreenshotFailure(job, errorCode);
                        }
                    });
        } catch (Exception ex) {
            Log.e(TAG, "takeScreenshot failed", ex);
            trace.recordIfCollecting("SCREENSHOT_THREW", context.packageName, context.activityClass,
                    ex.getClass().getSimpleName());
            if (isStillOnCapture(context) && transaction != null) {
                pipeline.recordOcrFailure(transaction,
                        failureSource(context, ChannelStatus.CAPTURE_FAILED, "screenshot_throw"),
                        ex.getMessage());
            }
            ocrInFlight.set(false);
        }
        return true;
    }

    private void onScreenshotFailure(OcrJob job, int errorCode) {
        CaptureContext context = job.context;
        ChannelStatus status = errorCode
                == AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS
                ? ChannelStatus.PERMISSION_MISSING : ChannelStatus.CAPTURE_FAILED;
        trace.recordIfCollecting("SCREENSHOT_FAILED", context.packageName, context.activityClass,
                "status=" + status.wireName + ";error=" + errorCode);
        try {
            if (isStillOnCapture(context)) {
                if (job.transaction != null) {
                    SourceSnapshot failure = failureSource(context, status,
                            "screenshot_error_" + errorCode);
                    pipeline.recordOcrFailure(job.transaction, failure,
                            "screenshot_error_" + errorCode);
                }
            } else {
                trace.recordIfCollecting("SCREENSHOT_FAILURE_DISCARDED", context.packageName,
                        context.activityClass, "window_changed");
            }
        } finally {
            ocrInFlight.set(false);
        }
    }

    private void freezeAndRecognize(OcrJob job, AccessibilityService.ScreenshotResult result) {
        CaptureContext context = job.context;
        Bitmap frozen = null;
        HardwareBuffer buffer = null;
        Bitmap wrapped = null;
        long screenshotMs = 0L;
        long memoryDeltaKb = 0L;
        boolean accepted = false;
        try {
            buffer = result.getHardwareBuffer();
            ColorSpace colorSpace = result.getColorSpace();
            if (colorSpace == null) colorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
            wrapped = Bitmap.wrapHardwareBuffer(buffer, colorSpace);
            if (wrapped == null) throw new IllegalStateException("wrapHardwareBuffer returned null");
            frozen = wrapped.copy(Bitmap.Config.ARGB_8888, false);
            screenshotMs = SystemClock.elapsedRealtime() - job.triggerAtRealtime;
            Debug.MemoryInfo after = new Debug.MemoryInfo();
            Debug.getMemoryInfo(after);
            memoryDeltaKb = Math.max(0L, after.getTotalPss() - job.baseline.getTotalPss());
            accepted = isStillOnCapture(context);
            if (!accepted) {
                trace.recordIfCollecting("SCREENSHOT_DISCARDED", context.packageName,
                        context.activityClass, "window_or_session_changed");
            } else if (trace.isCollecting()) {
                JSONObject extra = new JSONObject();
                try {
                    extra.put("screenshot_ms", screenshotMs);
                    extra.put("memory_delta_kb", memoryDeltaKb);
                    extra.put("width", frozen.getWidth());
                    extra.put("height", frozen.getHeight());
                } catch (Exception ignored) {
                    // 仅诊断。
                }
                trace.record("SCREENSHOT_FROZEN", context.packageName, context.activityClass,
                        "copied", extra);
            }
        } catch (Exception ex) {
            Log.e(TAG, "freeze failed", ex);
            trace.recordIfCollecting("SCREENSHOT_FREEZE_FAILED", context.packageName,
                    context.activityClass, ex.getClass().getSimpleName());
            accepted = false;
            try {
                if (isStillOnCapture(context) && job.transaction != null) {
                    pipeline.recordOcrFailure(job.transaction,
                            failureSource(context, ChannelStatus.CAPTURE_FAILED, "freeze_failed"),
                            "freeze_failed:" + ex.getMessage());
                }
            } finally {
                ocrInFlight.set(false);
            }
            if (frozen != null && !frozen.isRecycled()) frozen.recycle();
            if (wrapped != null && !wrapped.isRecycled()) wrapped.recycle();
            if (buffer != null) buffer.close();
            return;
        } finally {
            if (wrapped != null && !wrapped.isRecycled()) wrapped.recycle();
            if (buffer != null) buffer.close();
        }
        if (frozen == null || !accepted) {
            if (frozen != null && !frozen.isRecycled()) frozen.recycle();
            ocrInFlight.set(false);
            return;
        }
        final Bitmap bitmap = frozen;
        final long screenshotFinal = screenshotMs;
        final long memoryFinal = memoryDeltaKb;
        try {
            ocrExecutor.execute(() -> recognize(job, bitmap, screenshotFinal, memoryFinal));
        } catch (RejectedExecutionException ex) {
            if (!bitmap.isRecycled()) bitmap.recycle();
            ocrInFlight.set(false);
            trace.recordIfCollecting("OCR_EXECUTOR_REJECTED", context.packageName,
                    context.activityClass, "executor_rejected");
        }
    }

    private void recognize(OcrJob job, Bitmap bitmap, long screenshotMs, long memoryDeltaKb) {
        CaptureContext context = job.context;
        try {
            if (!isStillOnCapture(context)
                    || CapturePolicy.isChatActivity(context.activityClass, null)) {
                trace.recordIfCollecting("OCR_DISCARDED", context.packageName,
                        context.activityClass, "window_or_chat_changed_before_ocr");
                return;
            }
            long ocrStart = SystemClock.elapsedRealtime();
            trace.recordIfCollecting("OCR_STARTED", context.packageName, context.activityClass,
                    "recognizing");
            OcrEngine.OcrResult result;
            try {
                result = ocr.recognize(bitmap);
            } finally {
                if (!bitmap.isRecycled()) bitmap.recycle();
            }
            long ocrMs = SystemClock.elapsedRealtime() - ocrStart;
            if (!result.success) {
                trace.recordIfCollecting("OCR_FAILED", context.packageName, context.activityClass,
                        "engine_failure");
                if (isStillOnCapture(context) && job.transaction != null) {
                    pipeline.recordOcrFailure(job.transaction,
                            failureSource(context, ChannelStatus.CAPTURE_FAILED,
                                    "ocr_failed:" + result.error), result.error);
                }
                return;
            }
            String text = result.text == null ? "" : result.text;
            PageSignal signal = detector.detectText(text, context.activityClass,
                    text.trim().isEmpty());
            if (!signal.detected) {
                trace.recordIfCollecting("OCR_DISCARDED", context.packageName,
                        context.activityClass, "not_a_payment_page_after_ocr");
                return;
            }
            ParsedFields parsed = parser.parse(text, signal, System.currentTimeMillis());
            applyOcrMerchantFallback(parsed, text, job.expectedCents);
            traceParsed("OCR_PARSED", context.packageName, context.activityClass, null, signal, parsed);
            if (CapturePolicy.shouldIgnoreSocialIncome(parsed.type,
                    captureState.socialTransferIncomeEnabled())) {
                trace.recordIfCollecting("SOCIAL_INCOME_IGNORED", context.packageName,
                        context.activityClass, "ocr_social_income_off");
                return;
            }
            if (parsed.type == null) {
                trace.recordIfCollecting("OCR_DISCARDED", context.packageName,
                        context.activityClass, "type_unknown_after_ocr");
                return;
            }
            if (job.transaction != null && job.transaction.type != null
                    && parsed.type != job.transaction.type) {
                trace.recordIfCollecting("OCR_DISCARDED", context.packageName,
                        context.activityClass, "type_mismatch_with_accessibility");
                return;
            }
            if (!isStillOnCapture(context)) {
                trace.recordIfCollecting("OCR_DISCARDED", context.packageName,
                        context.activityClass, "window_changed_during_ocr");
                return;
            }
            long ocrMsFinal = ocrMs;
            ChannelStatus status = text.trim().isEmpty()
                    ? ChannelStatus.EMPTY_TEXT : ChannelStatus.SUCCESS;
            SourceSnapshot source = source(context, CaptureChannel.OCR, status, parsed, null,
                    signal, screenshotMs, ocrMsFinal,
                    SystemClock.elapsedRealtime() - job.triggerAtRealtime,
                    Math.max(0, result.confidence));
            source = withMeta(source, "memory_delta_kb", memoryDeltaKb);
            Transaction updated = pipeline.recordOcr(job.transaction, parsed, signal, source,
                    job.expectedCents);
            if (job.transaction == null && updated != null) {
                // 空树 OCR 已生成交易；同一会话后续即便出现可读无障碍文本，也不能再记一笔。
                sessionTransaction = updated;
                accessibilityRecorded = true;
            }
            if (trace.isCollecting()) {
                JSONObject extra = new JSONObject();
                try {
                    extra.put("transaction_id", updated == null ? 0L : updated.id);
                    extra.put("pending", updated != null
                            && updated.status
                            != io.github.localledger.model.TransactionStatus.CONFIRMED);
                    extra.put("amount_present", updated != null && updated.amountCents != null);
                    extra.put("merchant_present", updated != null && updated.merchant != null
                            && !updated.merchant.trim().isEmpty());
                } catch (Exception ignored) {
                    // 仅诊断。
                }
                trace.record("OCR_RECORDED", context.packageName, context.activityClass,
                        "merged", extra);
            }
            Log.i(TAG, "OCR done in " + ocrMsFinal + "ms, text=" + text.length());
        } finally {
            if (!bitmap.isRecycled()) bitmap.recycle();
            ocrInFlight.set(false);
        }
    }

    /**
     * 检查包、代次、session、窗口 ID 仍与截图时一致，并通过窗口清单确认该主窗口仍在前台。
     * 任一不满足则丢弃，不把旧页面的 OCR 写到新页面/新交易。
     */
    private boolean isStillOnCapture(CaptureContext context) {
        if (context == null || !context.packageName.equals(currentPackage)
                || context.generation != generation || !context.sessionId.equals(sessionId)
                || context.windowId != currentWindowId) return false;
        try {
            WindowSurvey survey = NodeSnapshotter.captureWindows(service, currentPackage,
                    "", "", currentActivityClass, null);
            return survey.targetForeground && survey.primary != null
                    && survey.primary.windowId == context.windowId;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void traceSurvey(String stage, String packageName, String activity,
                             WindowSurvey survey, String reason) {
        if (!trace.isCollecting()) return;
        JSONObject extra = new JSONObject();
        try {
            extra.put("activity_class", activity == null ? "" : activity);
            extra.put("target_foreground", survey.targetForeground);
            extra.put("reason", survey.reason == null ? "" : survey.reason);
            JSONArray windows = new JSONArray();
            for (CaptureWindowInfo w : survey.windows) {
                JSONObject item = new JSONObject();
                item.put("window_id", w.windowId);
                item.put("type", w.type);
                item.put("active", w.active);
                item.put("focused", w.focused);
                item.put("node_count", w.nodeCount);
                item.put("text_len", w.textLength);
                item.put("get_text_empty", w.getTextEmpty);
                item.put("selected", w.selected);
                item.put("area", w.area());
                windows.put(item);
            }
            extra.put("windows", windows);
            if (survey.primary != null) {
                PageSnapshot p = survey.primary;
                extra.put("window_id", p.windowId);
                extra.put("nodes", p.nodeCount);
                extra.put("text_len", p.allText().length());
                extra.put("get_text_empty", p.getTextEmpty);
                extra.put("sensitive_nodes", p.sensitiveNodeCount);
                extra.put("sensitive_empty", p.sensitiveEmptyCount);
                extra.put("class_count", p.classNames.size());
                extra.put("view_id_count", p.keyViewIds.size());
            }
        } catch (Exception ignored) {
            // 诊断附属字段失败不影响门控/记账。
        }
        trace.record(stage, packageName, survey.primary == null ? "" : survey.primary.className,
                reason, extra);
    }

    private void traceNotDetected(String packageName, String activity, PageSnapshot snapshot,
                                  PageSignal signal) {
        if (!trace.isCollecting()) return;
        JSONObject extra = new JSONObject();
        try {
            extra.put("activity_class", activity == null ? "" : activity);
            extra.put("page_reason", signal.reason);
            extra.put("strong", signal.strong);
            extra.put("text_len", snapshot.allText().length());
            extra.put("window_id", snapshot.windowId);
            extra.put("text_node_count", snapshot.textNodes.size());
        } catch (Exception ignored) {
            // 仅诊断。
        }
        trace.record("PAGE_NOT_DETECTED", packageName, snapshot.className,
                signal.reason == null ? "none" : signal.reason, extra);
    }

    private void traceParsed(String stage, String packageName, String activity, PageSnapshot snapshot,
                             PageSignal signal, ParsedFields parsed) {
        if (!trace.isCollecting()) return;
        JSONObject extra = parsedExtra(snapshot == null ? "" : snapshot.allText(), signal, parsed);
        try {
            extra.put("activity_class", activity == null ? "" : activity);
        } catch (Exception ignored) {
            // 仅诊断。
        }
        trace.record(stage, packageName, activity, parsed.type == null ? "type_unknown"
                : parsed.type.wireName, extra);
    }

    private JSONObject parsedExtra(String text, PageSignal signal, ParsedFields parsed) {
        JSONObject extra = new JSONObject();
        try {
            extra.put("page_detected", signal.detected);
            extra.put("page_strong", signal.strong);
            extra.put("page_reason", signal.reason == null ? "" : signal.reason);
            extra.put("page_confidence", signal.confidence);
            extra.put("type", parsed.type == null ? "" : parsed.type.wireName);
            extra.put("amount_present", parsed.amountCents != null);
            extra.put("merchant_present", parsed.merchant != null && !parsed.merchant.trim().isEmpty());
            extra.put("page_time_present", parsed.pageTime != null);
            extra.put("confidence", parsed.confidence);
            extra.put("text_len", text == null ? 0 : text.length());
            JSONArray reasons = new JSONArray();
            for (PendingReason reason : parsed.reasons) reasons.put(reason.name());
            extra.put("pending_reasons", reasons);
            String summary = trace.optionalPageSummary(text);
            if (summary != null) extra.put("sanitized_page_summary", summary);
        } catch (Exception ignored) {
            // 诊断附属字段失败不影响解析主流程。
        }
        return extra;
    }

    private static void applyOcrMerchantFallback(ParsedFields parsed, String text,
                                                 Long expectedCents) {
        if (parsed == null || !isBlank(parsed.merchant)) return;
        Long targetAmount = expectedCents != null ? expectedCents : parsed.amountCents;
        String merchant = OcrMerchantExtractor.extract(text, targetAmount);
        if (merchant.isEmpty()) return;
        parsed.merchant = merchant;
        parsed.reasons.remove(PendingReason.MISSING_MERCHANT);
        parsed.confidence = Math.max(parsed.confidence, 0.80d);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private SourceSnapshot source(CaptureContext context, CaptureChannel channel,
                                  ChannelStatus status, ParsedFields parsed,
                                  PageSnapshot snapshot, PageSignal signal, long screenshotMs,
                                  long ocrMs, long ocrEndToEndMs, long ocrConfidence) {
        long eventTime = snapshot == null ? context.eventAt : snapshot.capturedAtEpoch;
        Long pageTime = parsed.pageTime;
        String summary = parsed.rawSummary == null ? "" : parsed.rawSummary;
        String sha = parsed.rawSha256 == null ? "" : parsed.rawSha256;
        JSONObject meta = new JSONObject();
        try {
            meta.put("channel", channel.wireName);
            meta.put("status", status.wireName);
            meta.put("session_id", context.sessionId);
            meta.put("window_id", context.windowId);
            meta.put("activity_class", context.activityClass);
            if (signal != null) {
                meta.put("page_reason", signal.reason);
                meta.put("page_confidence", signal.confidence);
                meta.put("activity_class", signal.activityClass);
                meta.put("strong", signal.strong);
                meta.put("empty_text", signal.emptyText);
            }
            if (snapshot != null) {
                meta.put("class_names", new JSONArray(snapshot.classNames));
                meta.put("key_view_ids", new JSONArray(snapshot.keyViewIds));
                meta.put("node_count", snapshot.nodeCount);
                meta.put("sensitive_node_count", snapshot.sensitiveNodeCount);
                meta.put("sensitive_empty_count", snapshot.sensitiveEmptyCount);
                meta.put("get_text_empty", snapshot.getTextEmpty);
                meta.put("page_detect_to_text_ms",
                        Math.max(0, snapshot.capturedAtEpoch - context.eventAt));
            }
            meta.put("screenshot_ms", screenshotMs);
            meta.put("ocr_ms", ocrMs);
            meta.put("ocr_end_to_end_ms", ocrEndToEndMs);
            meta.put("ocr_confidence", ocrConfidence);
            boolean afterGap = captureState.consumeFirstAfterGap();
            meta.put("first_payment_after_gap", afterGap);
            meta.put("service_gap_ms", captureState.lastGapMs());
            if (parsed.metaJson != null && !parsed.metaJson.isEmpty()) {
                meta.put("parser", new JSONObject(parsed.metaJson));
            }
        } catch (Exception ignored) {
            // meta 不阻塞记账。
        }
        return new SourceSnapshot(channel, status, context.packageName, parsed.amountCents,
                parsed.merchant, eventTime, pageTime, parsed.confidence, summary, sha,
                null, meta.toString(), context.sessionId,
                signal != null && signal.emptyText);
    }

    private SourceSnapshot withMeta(SourceSnapshot source, String key, long value) {
        try {
            JSONObject meta = new JSONObject(source.metaJson);
            meta.put(key, value);
            return new SourceSnapshot(source.channel, source.status, source.packageName,
                    source.amountCents, source.merchant, source.eventTime, source.pageTime,
                    source.confidence, source.rawSummary, source.rawSha256,
                    source.notificationPostTime, meta.toString(), source.sessionId,
                    source.textEmpty);
        } catch (Exception ex) {
            return source;
        }
    }

    private SourceSnapshot failureSource(CaptureContext context, ChannelStatus status, String reason) {
        String summary = Sanitizer.summarize(reason, AppConfig.MAX_RAW_SUMMARY_CHARS);
        String meta = "{}";
        try {
            meta = new JSONObject().put("error", reason).toString();
        } catch (Exception ignored) {
            // 空 JSON 也合法。
        }
        return new SourceSnapshot(CaptureChannel.OCR, status, context.packageName, null, "",
                context.eventAt, null, 0.1d, summary, Sanitizer.sha256Hex(reason), null,
                meta, context.sessionId, true);
    }

    public void shutdown() {
        main.removeCallbacks(debounceTask);
        main.removeCallbacks(confirmationTask);
        main.removeCallbacks(emptyOcrTask);
        clearPendingSource();
        trace.record("COORDINATOR_SHUTDOWN", currentPackage, currentActivityClass, "shutdown");
        ocrInFlight.set(false);
        screenshotExecutor.shutdownNow();
        ocrExecutor.shutdownNow();
    }

    private static final class CaptureContext {
        final String packageName;
        final String activityClass;
        final int windowId;
        final String sessionId;
        final long generation;
        final long eventAt;

        CaptureContext(String packageName, String activityClass, int windowId, String sessionId,
                       long generation, long eventAt) {
            this.packageName = packageName;
            this.activityClass = activityClass == null ? "" : activityClass;
            this.windowId = windowId;
            this.sessionId = sessionId;
            this.generation = generation;
            this.eventAt = eventAt;
        }
    }

    private static final class Confirmation {
        final String packageName;
        final String activityClass;
        final int windowId;
        final long generation;
        final String sessionId;
        final Long amountCents;
        final TransactionType type;
        final String merchant;
        final String eventClassName;
        final String eventText;

        Confirmation(String packageName, String activityClass, int windowId, long generation,
                     String sessionId, ParsedFields parsed, String eventClassName, String eventText) {
            this.packageName = packageName;
            this.activityClass = activityClass == null ? "" : activityClass;
            this.windowId = windowId;
            this.generation = generation;
            this.sessionId = sessionId;
            this.amountCents = parsed.amountCents;
            this.type = parsed.type;
            this.merchant = parsed.merchant;
            this.eventClassName = eventClassName == null ? "" : eventClassName;
            this.eventText = eventText == null ? "" : eventText;
        }
    }

    private static final class EmptyOcrCandidate {
        final String packageName;
        final String activityClass;
        final int windowId;
        final long generation;
        final String sessionId;

        EmptyOcrCandidate(String packageName, String activityClass, int windowId,
                           long generation, String sessionId) {
            this.packageName = packageName == null ? "" : packageName;
            this.activityClass = activityClass == null ? "" : activityClass;
            this.windowId = windowId;
            this.generation = generation;
            this.sessionId = sessionId == null ? "" : sessionId;
        }
    }

    private static final class OcrJob {
        final CaptureContext context;
        final Transaction transaction;
        final Long expectedCents;
        final long triggerAtRealtime;
        final Debug.MemoryInfo baseline = new Debug.MemoryInfo();

        OcrJob(CaptureContext context, Transaction transaction, Long expectedCents,
               long triggerAtRealtime) {
            this.context = context;
            this.transaction = transaction;
            this.expectedCents = expectedCents;
            this.triggerAtRealtime = triggerAtRealtime;
        }
    }
}
