package com.galaxyuniversalio;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.view.HapticFeedbackConstants;
import android.view.SoundEffectConstants;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ProgressBar;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.print.PrintManager;
import android.print.PrintAttributes;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.IOException;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** M0.9: USB inventory, eSCL scan controls, accessible task-first UI, printer/PTP diagnostics. */
public final class MainActivity extends Activity {
    private static final int REQUEST_CREATE_REPORT = 1001;
    private static final int REQUEST_OPEN_RAW_JOB = 1002;
    private static final int REQUEST_OPEN_PDF = 1003;
    private static final int REQUEST_SAVE_PTP_JPEG = 1004;
    private static final int REQUEST_SAVE_ESCL_PDF = 1005;
    private static final int REQUEST_OPEN_IPP_PDF = 1006;
    private static final int REQUEST_OPEN_WF_PS3_PDF = 1007;
    private static final String STATE_IPP_DEVICE_NAME = "pending_ipp_device_name";
    private static final String STATE_IPP_VID = "pending_ipp_vid";
    private static final String STATE_IPP_PID = "pending_ipp_pid";
    private static final String STATE_SCAN_HOST = "pending_scan_host";
    private static final String STATE_SCAN_USB = "pending_scan_usb";
    private static final String STATE_SCAN_FEEDER = "pending_scan_feeder";
    private static final String STATE_SCAN_DEVICE = "pending_scan_device";
    private static final String STATE_SCAN_VID = "pending_scan_vid";
    private static final String STATE_SCAN_PID = "pending_scan_pid";
    private static final String STATE_PTP_DEVICE_NAME = "pending_ptp_device_name";
    private static final String STATE_PTP_VID = "pending_ptp_vid";
    private static final String STATE_PTP_PID = "pending_ptp_pid";
    private static final String STATE_PRINT_DEVICE_NAME = "pending_print_device_name";
    private static final String STATE_PRINT_VID = "pending_print_vid";
    private static final String STATE_PRINT_PID = "pending_print_pid";
    private static final String STATE_EXPORT_SNAPSHOT = "pending_export_snapshot";
    private static final String STATE_SERIAL = "include_serial";
    private static final String STATE_PAGE = "active_page";
    private static final String STATE_LAN_ADDRESS = "lan_address";
    private static final String STATE_FEEDER_SELECTED = "feed_selected";
    private static final String STATE_SHOW_REPORT = "show_report";
    private static final String STATE_SELECTED_USB = "selected_usb_path";
    private static final String STATE_STATUS_SCAN = "status_scan";
    private static final String STATE_STATUS_PRINT = "status_print";
    private static final String STATE_STATUS_DEVICES = "status_devices";


    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final AtomicBoolean scanInProgress = new AtomicBoolean(false);
    private volatile Thread scanWorker;
    private volatile EsclScanClient.Transport activeScanTransport;
    private volatile boolean scanCancellationRequested;
    private Button cancelScanButton;
    private ProgressBar scanProgress;
    private LinearLayout scanProgressCard;
    private ScrollView wholePage;
    private LinearLayout heroCard;
    private LinearLayout scanPanel, printPanel, devicePanel;
    private Button scanTabButton, printTabButton, devicesTabButton;
    private TextView usbHintView;
    // Open the USB inventory first: wired peripheral use is the primary workflow.
    private int activePage = 2;
    private final String[] pageStatus = {
            "스캔할 장치를 선택하고 문서를 PDF로 저장하세요.",
            "PDF 또는 직접 USB 인쇄 방식을 선택하세요.",
            "USB 장치를 연결하고 접근 권한을 승인하세요."
    };
    private boolean reportExpanded = false;

    private final List<UsbDevice> displayedDevices = new ArrayList<>();
    private UsbManager usbManager;
    private UsbProfileCatalog catalog = UsbProfileCatalog.empty();
    private TextView statusView;
    private TextView reportView;
    private Spinner deviceSpinner;
    private Button permissionButton;
    private Button printerProbeButton;
    private Button rawPrintButton;
    private Button ptpImportButton;
    private Button usbEsclButton, usbCheckButton;
    private LinearLayout usbScanCard;
    private CheckBox usbFeeder;
    private String lastUsbTrace = "";
    private Button ippPdfButton;
    private Button wfProfileButton;
    private Button wfPs3PdfButton;
    private volatile UsbPrinterProfile wfC5390Profile;
    private String pendingIppDeviceName;
    private int pendingIppVid, pendingIppPid;
    private EditText lanHostInput;
    private LanEsclDiscovery lanDiscovery;
    private CheckBox feederCheck;
    private String pendingScanHost;
    private String pendingScanDevice;
    private int pendingScanVid, pendingScanPid;
    private boolean pendingScanUsb, pendingScanFeeder;
    private CheckBox serialCheckbox;
    private String latestReport = "";
    private String latestPrinterProbe = "";
    private String pendingPrintDeviceName;
    private int pendingPrintVid;
    private int pendingPrintPid;
    private String pendingPtpDeviceName;
    private int pendingPtpVid;
    private int pendingPtpPid;
    private String pendingExportReport;
    private String catalogWarning = "";
    private String notice = "";
    private boolean receiverRegistered;
    private Integer pendingPrinterProbeId;
    private String pendingAttachedDeviceName;
    private String lastInventorySignature;
    private String selectedDevicePath;
    private TextView connectionStageView;
    private boolean soundEnabled;
    private boolean hapticsEnabled;
    private ToneGenerator feedbackTone;
    private static final String UI_PREFERENCES = "ui_presentation";

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && UsbPermissionReceiver.ACTION_RESULT.equals(intent.getAction())) {
                // The broadcast boolean itself is not a trusted permission oracle.
                String deviceName = intent.getStringExtra(UsbPermissionReceiver.EXTRA_DEVICE_NAME);
                UsbDevice device = null;
                try {
                    if (usbManager != null && deviceName != null) {
                        device = usbManager.getDeviceList().get(deviceName);
                    }
                } catch (RuntimeException ignored) { }
                boolean granted = device != null && usbManager.hasPermission(device);
                boolean resumeProbe = device != null && pendingPrinterProbeId != null
                        && pendingPrinterProbeId == device.getDeviceId();
                if (resumeProbe || device == null) pendingPrinterProbeId = null;
                if (granted && resumeProbe) {
                    refreshInventory();
                    probePrinter(device);
                    return;
                }
                notice = granted ? "USB 접근 권한이 승인되었습니다."
                        : "USB 권한이 없거나 장치가 분리되었습니다.";
                if (activePage == 0 && !scanInProgress.get()) scanStatus(notice);
            } else if (intent != null
                    && UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) {
                rememberAttachedDevice(intent);
            } else if (intent != null
                    && UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction())) {
                UsbDevice detached = deviceFromIntent(intent);
                if (detached != null && detached.getDeviceName().equals(pendingAttachedDeviceName)) {
                    pendingAttachedDeviceName = null;
                }
                notice = "USB 분리 이벤트를 감지했습니다. 연결 상태를 다시 확인합니다.";
            } else {
                notice = "";
            }
            refreshInventory();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        soundEnabled = getSharedPreferences(UI_PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean("sound", false);
        hapticsEnabled = getSharedPreferences(UI_PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean("haptics", true);
        try {
            wfC5390Profile = UsbPrinterProfile.loadBundled(this);
        } catch (IOException e) {
            notice = "내장 WF-C5390 설정을 읽지 못했습니다.";
        }
        if (state != null) {
            pendingExportReport = state.getString(STATE_EXPORT_SNAPSHOT);
            if (state.getString("lastUsbTrace") != null) lastUsbTrace = state.getString("lastUsbTrace");
            activePage = state.getInt(STATE_PAGE);
            reportExpanded = state.getBoolean(STATE_SHOW_REPORT, false);
            selectedDevicePath = state.getString(STATE_SELECTED_USB);
            if (state.getString(STATE_STATUS_SCAN) != null)
                pageStatus[0] = state.getString(STATE_STATUS_SCAN);
            if (state.getString(STATE_STATUS_PRINT) != null)
                pageStatus[1] = state.getString(STATE_STATUS_PRINT);
            if (state.getString(STATE_STATUS_DEVICES) != null)
                pageStatus[2] = state.getString(STATE_STATUS_DEVICES);
            pendingPrintDeviceName = state.getString(STATE_PRINT_DEVICE_NAME);
            pendingPrintVid = state.getInt(STATE_PRINT_VID);
            pendingPrintPid = state.getInt(STATE_PRINT_PID);
            pendingPtpDeviceName = state.getString(STATE_PTP_DEVICE_NAME);
            pendingPtpVid = state.getInt(STATE_PTP_VID);
            pendingPtpPid = state.getInt(STATE_PTP_PID);
            pendingScanHost = state.getString(STATE_SCAN_HOST);
            pendingScanDevice = state.getString(STATE_SCAN_DEVICE);
            pendingScanVid = state.getInt(STATE_SCAN_VID);
            pendingScanPid = state.getInt(STATE_SCAN_PID);
            pendingScanUsb = state.getBoolean(STATE_SCAN_USB, false);
            pendingScanFeeder = state.getBoolean(STATE_SCAN_FEEDER, false);
            pendingIppDeviceName = state.getString(STATE_IPP_DEVICE_NAME);
            pendingIppVid = state.getInt(STATE_IPP_VID);
            pendingIppPid = state.getInt(STATE_IPP_PID);
        }
        try (InputStreamReader input = new InputStreamReader(
                getAssets().open("profiles.tsv"), StandardCharsets.UTF_8)) {
            catalog = UsbProfileCatalog.load(input);
        } catch (IOException e) {
            catalogWarning = "프로파일 목록을 읽지 못했습니다: " + e.getMessage();
        }
        buildUi();
        if (state != null) {
            serialCheckbox.setChecked(state.getBoolean(STATE_SERIAL, false));
            lanHostInput.setText(state.getString(STATE_LAN_ADDRESS));
            feederCheck.setChecked(state.getBoolean(STATE_FEEDER_SELECTED, false));
            usbFeeder.setChecked(state.getBoolean("usbFeeder", true));
        }
        if (state == null && rememberAttachedDevice(getIntent())) activePage = 2;
        showPage(activePage);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (rememberAttachedDevice(intent)) {
            showPage(2);
            refreshInventory();
        }
    }

    private static UsbDevice deviceFromIntent(Intent intent) {
        if (intent == null) return null;
        try {
            return Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class)
                    : intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private boolean rememberAttachedDevice(Intent intent) {
        if (intent == null || !UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) {
            return false;
        }
        UsbDevice attached = deviceFromIntent(intent);
        if (attached == null) {
            notice = "USB 연결 알림을 받았지만 Android에서 장치 정보를 전달하지 않았습니다.";
        } else {
            pendingAttachedDeviceName = attached.getDeviceName();
            notice = "새 USB 장치를 감지했습니다. Android 장치 목록과 접근 권한을 확인하세요.";
        }
        return true;
    }

    private static final int INK = 0xFF14233B;
    private static final int MUTED = 0xFF52647C;
    private static final int PRIMARY = 0xFF1856CD;
    private static final int BORDER = 0xFFDEE7F2;
    private static final int PALE = 0xFFF4F7FC;
    private static final int WHITE = 0xFFFFFFFF;

    private GradientDrawable rounded(int color, int stroke, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        if (stroke != 0) bg.setStroke(dp(1), stroke);
        return bg;
    }

    private LinearLayout vertical() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private LinearLayout card() {
        LinearLayout box = vertical();
        box.setPadding(dp(18), dp(18), dp(18), dp(18));
        box.setBackground(rounded(WHITE, BORDER, 20));
        return box;
    }

    private void addCard(LinearLayout parent, LinearLayout child) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        parent.addView(child, lp);
    }

    private TextView text(String content, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(content);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setLineSpacing(dp(2), 1.04f);
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }

    private void addText(LinearLayout parent, String content, int size, int color, boolean bold, int bottom) {
        TextView t = text(content, size, color, bold);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(bottom);
        parent.addView(t, lp);
    }

    private void styleButton(Button button, boolean important) {
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setMinHeight(dp(54));
        button.setTypeface(Typeface.DEFAULT, important ? Typeface.BOLD : Typeface.NORMAL);
        // Disabled USB actions must not appear active when no device is present.
        int[][] states = {new int[] {-android.R.attr.state_enabled}, new int[] {}};
        button.setTextColor(new ColorStateList(states,
                new int[] {0xFF64748B, important ? WHITE : INK}));
        button.setBackgroundTintList(new ColorStateList(states,
                new int[] {0xFFE3E8F0, important ? PRIMARY : 0xFFE7EFFB}));
    }

    private void addButton(LinearLayout parent, Button button) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        parent.addView(button, lp);
    }

    private void buildUi() {
        LinearLayout root = vertical();
        root.setPadding(dp(16), dp(16), dp(16), dp(22));
        root.setBackgroundColor(PALE);

        LinearLayout hero = vertical();
        heroCard = hero;
        hero.setPadding(dp(20), dp(20), dp(20), dp(20));
        GradientDrawable heroGradient = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF102040, 0xFF164D99, 0xFF0E7294});
        heroGradient.setCornerRadius(dp(22));
        hero.setBackground(heroGradient);
        addText(hero, "GALAXY  ·  UNIVERSAL I/O", 12, 0xFFD2E7FF, true, 6);
        addText(hero, "USB 인쇄 · 스캔", 27, WHITE, true, 6);
        addText(hero, "케이블 연결부터 PDF 출력과 저장까지", 13, WHITE, false, 12);
        addText(hero, "USB 직접 연결  ·  오프라인 작업 우선", 12, 0xFFD2F4F0, false, 0);
        addCard(root, hero);

        LinearLayout statusCard = card();
        addText(statusCard, "연결 및 작업 상태", 13, MUTED, true, 5);
        statusView = text("시작할 준비가 되었습니다.", 14, INK, true);
        statusView.setMinHeight(dp(32));
        // Let TalkBack read the actual dynamic status, not a static accessibility label.
        statusView.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusCard.addView(statusView);
        addCard(root, statusCard);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setPadding(dp(4), dp(4), dp(4), dp(4));
        nav.setBackground(rounded(0xFFE7ECF5, 0, 15));
        scanTabButton = new Button(this);
        scanTabButton.setText("스캔");
        printTabButton = new Button(this);
        printTabButton.setText("인쇄");
        devicesTabButton = new Button(this);
        devicesTabButton.setText("장치 · 진단");
        Button[] tabs = {scanTabButton, printTabButton, devicesTabButton};
        for (int i = 0; i < tabs.length; i++) {
            final int selected = i;
            Button tab = tabs[i];
            tab.setAllCaps(false);
            tab.setMinHeight(dp(52));
            tab.setTextSize(13);
            tab.setOnClickListener(v -> {
                if (activePage != selected) {
                    showPage(selected);
                    feedbackTap();
                }
            });
            nav.addView(tab, new LinearLayout.LayoutParams(0, -2, 1));
        }
        // The tab bar is mounted after the scrolling content so it remains visible.
        scanPanel = vertical();
        LinearLayout scanCard = card();
        addText(scanCard, "문서 스캔", 21, INK, true, 5);
        addText(scanCard, "스캐너에서 문서를 가져와 PDF로 저장합니다.", 13, MUTED, false, 18);
        addText(scanCard, "스캐너 네트워크 주소", 14, INK, true, 4);
        lanHostInput = new EditText(this);
        lanHostInput.setSingleLine(true);
        lanHostInput.setTextSize(15);
        lanHostInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        lanHostInput.setHint("예: 192.168.1.100:8080");
        lanHostInput.setContentDescription("네트워크 eSCL 스캐너의 사설 IPv4 주소");
        lanHostInput.setPadding(dp(14), dp(10), dp(14), dp(10));
        lanHostInput.setBackground(rounded(WHITE, BORDER, 13));
        lanHostInput.setMinHeight(dp(54));
        scanCard.addView(lanHostInput, new LinearLayout.LayoutParams(-1, -2));
        Button discoverLan = new Button(this);
        discoverLan.setText("같은 Wi-Fi에서 스캐너 찾기");
        styleButton(discoverLan, false);
        discoverLan.setOnClickListener(v -> discoverLanScanners());
        addButton(scanCard, discoverLan);
        feederCheck = new CheckBox(this);
        feederCheck.setText("자동 급지(ADF)로 여러 장 스캔");
        feederCheck.setTextSize(14);
        feederCheck.setTextColor(INK);
        feederCheck.setMinHeight(dp(48));
        scanCard.addView(feederCheck);
        Button lanScan = new Button(this);
        lanScan.setText("네트워크 스캔 → PDF 저장");
        styleButton(lanScan, true);
        lanScan.setOnClickListener(v -> chooseEsclPdfDestination(false));
        addButton(scanCard, lanScan);
        addText(scanCard, "스캐너와 같은 네트워크 연결 필요 · 평판 1장 또는 ADF 최대 12장 · JPEG/PNG 입력",
                12, MUTED, false, 0);

        usbScanCard = card();
        addText(usbScanCard, "USB 케이블로 스캔", 20, INK, true, 5);
        addText(usbScanCard, "선택한 USB 장치와 직접 통신합니다. 연결 검사는 종이를 급지하지 않습니다.",
                13, MUTED, false, 8);
        usbFeeder = new CheckBox(this);
        usbFeeder.setText("자동 급지 고속 모드 · 끄면 평판 1장");
        usbFeeder.setChecked(true);
        usbFeeder.setMinHeight(dp(48));
        usbFeeder.setTextColor(INK);
        usbScanCard.addView(usbFeeder);
        usbCheckButton = new Button(this);
        usbCheckButton.setText("USB 스캔 연결 검사");
        styleButton(usbCheckButton, false);
        usbCheckButton.setOnClickListener(v -> inspectUsbScanner());
        addButton(usbScanCard, usbCheckButton);
        usbEsclButton = new Button(this);
        usbEsclButton.setText("USB 스캔 → PDF 저장");
        styleButton(usbEsclButton, true);
        usbEsclButton.setOnClickListener(v -> chooseEsclPdfDestination(true));
        addButton(usbScanCard, usbEsclButton);
        addText(usbScanCard, "저장 위치를 선택하면 시작합니다. 단면 최대 12장 · 총 32 MiB · A4 기준",
                12, MUTED, false, 0);
        usbScanCard.setVisibility(View.GONE);

        LinearLayout progressCard = card();
        addText(progressCard, "스캔 진행 상태", 15, INK, true, 6);
        scanProgress = new ProgressBar(this);
        scanProgress.setIndeterminate(true);
        scanProgress.setVisibility(View.GONE);
        progressCard.addView(scanProgress);
        cancelScanButton = new Button(this);
        cancelScanButton.setText("스캔 취소");
        styleButton(cancelScanButton, false);
        cancelScanButton.setVisibility(View.GONE);
        cancelScanButton.setEnabled(false);
        cancelScanButton.setOnClickListener(v -> cancelActiveScan());
        addButton(progressCard, cancelScanButton);
        addText(progressCard, "스캔 중 진행 상황과 오류는 위의 작업 상태에 표시됩니다.", 12, MUTED, false, 0);
        progressCard.setVisibility(View.GONE);
        scanProgressCard = progressCard;
        addCard(scanPanel, progressCard);
        addCard(scanPanel, usbScanCard);
        addCard(scanPanel, scanCard);
        addText(scanPanel, "일부 제조사 전용 스캐너는 이 앱에서 지원하지 않습니다. 민감한 문서는 신뢰할 수 있는 네트워크에서만 스캔하세요.",
                12, MUTED, false, 12);
        root.addView(scanPanel);

        printPanel = vertical();
        LinearLayout systemPrintCard = card();
        addText(systemPrintCard, "PDF 인쇄", 21, INK, true, 5);
        addText(systemPrintCard, "USB 케이블로 인쇄하려면 연결 확인부터 시작하세요. 설치된 인쇄 서비스는 Android 인쇄 메뉴에서 사용할 수 있습니다.",
                13, MUTED, false, 12);
        Button pdfPrint = new Button(this);
        pdfPrint.setText("제조사 드라이버로 PDF 인쇄");
        styleButton(pdfPrint, true);
        pdfPrint.setOnClickListener(v -> choosePdfForSystemPrint());
        addButton(systemPrintCard, pdfPrint);
        Button checkUsb = new Button(this);
        checkUsb.setText("USB 연결 확인");
        styleButton(checkUsb, true);
        checkUsb.setOnClickListener(v -> checkUsbPrinter());
        addButton(systemPrintCard, checkUsb);
        Button printSettings = new Button(this);
        printSettings.setText("Android 인쇄 서비스 설정 열기");
        styleButton(printSettings, false);
        printSettings.setOnClickListener(v -> openPrintSettings());
        addButton(systemPrintCard, printSettings);
        Button vendorHelp = new Button(this);
        vendorHelp.setText("제조사별 연결 방법");
        styleButton(vendorHelp, false);
        vendorHelp.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("제조사별 Android 인쇄")
                .setItems(new String[]{"Epson", "HP", "Canon", "Samsung"}, (dialog, index) -> {
                    String[] guidance = {
                            "WF-C5390의 Epson Print Enabler와 Smart Panel은 같은 Wi-Fi에서 사용합니다. USB 직접 인쇄는 아래 WF-C5390 메뉴에서 연결 상태를 확인하세요.",
                            "HP Print Service Plugin은 프린터가 PCL3 또는 PCL5를 지원하고 휴대전화가 USB OTG를 지원할 때 USB 인쇄를 안내합니다.",
                            "Canon Print Service는 스마트폰과 프린터를 같은 Wi-Fi 네트워크에 연결합니다.",
                            "Samsung Print Service Plugin은 같은 무선 네트워크를 사용합니다. HP 지원 문서에 따르면 이 플러그인은 USB 인쇄를 지원하지 않습니다."
                    };
                    new AlertDialog.Builder(this).setTitle("연결 안내")
                            .setMessage(guidance[index])
                            .setNegativeButton("닫기", null)
                            .setPositiveButton("Android 인쇄 설정", (d, w) -> openPrintSettings())
                            .show();
                }).show());
        addButton(systemPrintCard, vendorHelp);
        addCard(printPanel, systemPrintCard);
        LinearLayout directPrintCard = card();
        addText(directPrintCard, "USB 직접 인쇄", 17, INK, true, 5);
        addText(directPrintCard, "USB 장치를 선택하고 권한을 허용한 뒤 이용하세요. 전송 성공과 실제 용지 출력은 다릅니다.",
                13, MUTED, false, 8);
        printerProbeButton = new Button(this);
        printerProbeButton.setText("프린터 상태 조회");
        styleButton(printerProbeButton, false);
        printerProbeButton.setOnClickListener(v -> probeSelectedPrinter());
        addButton(directPrintCard, printerProbeButton);
        rawPrintButton = new Button(this);
        rawPrintButton.setText("PRN / PCL / PS 파일 직접 전송");
        styleButton(rawPrintButton, false);
        rawPrintButton.setOnClickListener(v -> selectRawPrintDocument());
        addButton(directPrintCard, rawPrintButton);
        ippPdfButton = new Button(this);
        ippPdfButton.setText("USB IPP · PDF 직접 전송");
        styleButton(ippPdfButton, false);
        ippPdfButton.setOnClickListener(v -> chooseUsbIppPdf());
        addButton(directPrintCard, ippPdfButton);
        Button epsonSetup = new Button(this);
        epsonSetup.setText("WF-C5390 프린터 설정 확인");
        styleButton(epsonSetup, false);
        epsonSetup.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("WF-C5390 제어판 설정")
                .setMessage("설정 › 일반 설정 › 프린터 설정에서 다음 두 항목을 확인하세요.\n\n"
                        + "• USB를 통한 PC 연결: 사용\n"
                        + "• 인쇄 언어 › USB: PS3 (자동에서 출력이 안 될 때)\n\n"
                        + "설정이 잠겨 있으면 프린터 관리자에게 확인하세요.")
                .setPositiveButton("확인", null).show());
        addButton(directPrintCard, epsonSetup);
        wfProfileButton = new Button(this);
        wfProfileButton.setText("WF-C5390 온라인 설정 확인");
        styleButton(wfProfileButton, false);
        wfProfileButton.setOnClickListener(v -> downloadWfC5390Profile());
        addButton(directPrintCard, wfProfileButton);
        addText(directPrintCard, "모델 프로파일은 설정 데이터만 받습니다. 앱 내장 변환기가 PDF를 PS3로 바꾸며, 실제 출력은 프린터에서 확인해야 합니다.",
                12, MUTED, false, 5);
        wfPs3PdfButton = new Button(this);
        wfPs3PdfButton.setText("WF-C5390 · PDF → PS3 USB 인쇄");
        styleButton(wfPs3PdfButton, true);
        wfPs3PdfButton.setEnabled(false);
        wfPs3PdfButton.setOnClickListener(v -> chooseWfC5390Pdf());
        addButton(directPrintCard, wfPs3PdfButton);
        addCard(printPanel, directPrintCard);
        printPanel.setVisibility(View.GONE);
        root.addView(printPanel);

        devicePanel = vertical();
        LinearLayout deviceCard = card();
        addText(deviceCard, "USB 장치", 21, INK, true, 5);
        addText(deviceCard, "장치 연결 → 접근 권한 → 인쇄·스캔", 13, MUTED, false, 12);
        connectionStageView = text("01  장치 연결 확인 중", 15, INK, true);
        connectionStageView.setPadding(dp(14), dp(14), dp(14), dp(14));
        connectionStageView.setBackground(rounded(0xFFEAF3FF, 0, 14));
        deviceCard.addView(connectionStageView);
        usbHintView = text("Android USB 연결 상태를 확인합니다.", 13, MUTED, false);
        usbHintView.setPadding(0, dp(12), 0, dp(6));
        deviceCard.addView(usbHintView);
        deviceSpinner = new Spinner(this);
        deviceSpinner.setContentDescription("USB 장치 선택");
        deviceSpinner.setMinimumHeight(dp(52));
        deviceCard.addView(deviceSpinner);
        permissionButton = new Button(this);
        permissionButton.setText("선택한 USB 장치 접근 허용");
        styleButton(permissionButton, true);
        permissionButton.setOnClickListener(v -> requestSelectedDevicePermission());
        addButton(deviceCard, permissionButton);
        Button refresh = new Button(this);
        refresh.setText("장치 목록 새로고침");
        styleButton(refresh, false);
        refresh.setOnClickListener(v -> { notice = ""; refreshInventory(); });
        addButton(deviceCard, refresh);
        Button wiredPrint = new Button(this);
        wiredPrint.setText("PDF 인쇄 화면으로 이동");
        styleButton(wiredPrint, true);
        wiredPrint.setOnClickListener(v -> { showPage(1); feedbackTap(); });
        addButton(deviceCard, wiredPrint);
        Button wiredScan = new Button(this);
        wiredScan.setText("문서 스캔 화면으로 이동");
        styleButton(wiredScan, false);
        wiredScan.setOnClickListener(v -> { showPage(0); feedbackTap(); });
        addButton(deviceCard, wiredScan);
        addCard(devicePanel, deviceCard);

        LinearLayout imageCard = card();
        addText(imageCard, "USB 카메라·이미지", 17, INK, true, 6);
        addText(imageCard, "PTP 호환 장치에서 첫 번째 JPEG 사진을 가져옵니다. 일반 문서 스캐너 기능과는 다릅니다.",
                13, MUTED, false, 6);
        ptpImportButton = new Button(this);
        ptpImportButton.setText("PTP JPEG 가져오기");
        styleButton(ptpImportButton, false);
        ptpImportButton.setOnClickListener(v -> choosePtpJpegDestination());
        addButton(imageCard, ptpImportButton);
        addCard(devicePanel, imageCard);

        LinearLayout experienceCard = card();
        addText(experienceCard, "사용 환경", 17, INK, true, 5);
        addText(experienceCard, "효과음은 기본 꺼짐이며, 무음 모드에서는 재생하지 않습니다.",
                13, MUTED, false, 6);
        CheckBox soundOption = new CheckBox(this);
        soundOption.setText("작업 완료 · 오류 효과음");
        soundOption.setTextSize(14);
        soundOption.setMinHeight(dp(50));
        soundOption.setChecked(soundEnabled);
        soundOption.setOnCheckedChangeListener((button, checked) -> {
            soundEnabled = checked;
            getSharedPreferences(UI_PREFERENCES, Context.MODE_PRIVATE)
                    .edit().putBoolean("sound", checked).apply();
            if (checked) feedbackOutcome(true);
        });
        experienceCard.addView(soundOption);
        CheckBox hapticOption = new CheckBox(this);
        hapticOption.setText("화면 터치 · 결과 진동");
        hapticOption.setTextSize(14);
        hapticOption.setMinHeight(dp(50));
        hapticOption.setChecked(hapticsEnabled);
        hapticOption.setOnCheckedChangeListener((button, checked) -> {
            hapticsEnabled = checked;
            getSharedPreferences(UI_PREFERENCES, Context.MODE_PRIVATE)
                    .edit().putBoolean("haptics", checked).apply();
            if (checked) feedbackTap();
        });
        experienceCard.addView(hapticOption);
        addCard(devicePanel, experienceCard);

        LinearLayout reportCard = card();
        addText(reportCard, "장치 기술 진단", 17, INK, true, 5);
        addText(reportCard, "VID/PID, 인터페이스와 엔드포인트를 확인합니다. 개인 식별정보 공유에 주의하세요.",
                13, MUTED, false, 6);
        serialCheckbox = new CheckBox(this);
        serialCheckbox.setText("보고서에 시리얼번호 포함 (기본 꺼짐)");
        serialCheckbox.setTextSize(13);
        serialCheckbox.setMinHeight(dp(48));
        serialCheckbox.setOnCheckedChangeListener((v, checked) -> refreshInventory());
        reportCard.addView(serialCheckbox);
        Button toggleReport = new Button(this);
        toggleReport.setText("진단 상세 펼치기 / 접기");
        styleButton(toggleReport, false);
        toggleReport.setOnClickListener(v -> {
            reportExpanded = !reportExpanded;
            reportView.setVisibility(reportExpanded ? View.VISIBLE : View.GONE);
        });
        addButton(reportCard, toggleReport);
        Button export = new Button(this);
        export.setText("TXT 진단 보고서 저장");
        styleButton(export, false);
        export.setOnClickListener(v -> createReportDocument());
        addButton(reportCard, export);
        reportView = text("", 12, INK, false);
        reportView.setTextIsSelectable(true);
        reportView.setPadding(dp(8), dp(12), dp(8), dp(8));
        reportView.setVisibility(reportExpanded ? View.VISIBLE : View.GONE);
        reportCard.addView(reportView);
        addCard(devicePanel, reportCard);
        devicePanel.setVisibility(View.GONE);
        root.addView(devicePanel);

        deviceSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < displayedDevices.size()) {
                    selectedDevicePath = displayedDevices.get(position).getDeviceName();
                }
                updatePermissionButton();
                updateConnectionStage(displayedDevices);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { updatePermissionButton(); }
        });
        wholePage = new ScrollView(this);
        wholePage.setFillViewport(true);
        wholePage.addView(root);

        LinearLayout shell = vertical();
        shell.setBackgroundColor(PALE);
        shell.addView(wholePage, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout navigationDock = vertical();
        navigationDock.setPadding(dp(12), dp(8), dp(12), dp(8));
        navigationDock.setBackgroundColor(WHITE);
        navigationDock.addView(nav);
        shell.addView(navigationDock, new LinearLayout.LayoutParams(-1, -2));
        // Target SDK 36 draws behind system bars; reserve safe areas on 26+ devices.
        shell.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(
                        android.view.WindowInsets.Type.systemBars());
                shell.setPadding(0, bars.top, 0, bars.bottom);
            } else {
                shell.setPadding(0, insets.getSystemWindowInsetTop(),
                        0, insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        setContentView(shell);
    }

    private void feedbackTap() {
        if (wholePage == null) return;
        if (hapticsEnabled) wholePage.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        if (soundEnabled) wholePage.playSoundEffect(SoundEffectConstants.CLICK);
    }

    private void feedbackOutcome(boolean success) {
        if (wholePage != null && hapticsEnabled) {
            wholePage.performHapticFeedback(success ? HapticFeedbackConstants.CONFIRM
                    : HapticFeedbackConstants.REJECT);
        }
        if (!soundEnabled) return;
        try {
            AudioManager audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (audio == null || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
            if (feedbackTone == null) {
                feedbackTone = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 22);
            }
            feedbackTone.startTone(success ? ToneGenerator.TONE_PROP_ACK
                    : ToneGenerator.TONE_PROP_NACK, success ? 70 : 110);
        } catch (RuntimeException ignored) {
            // Audio hardware and notification policy must never block USB work.
        }
    }

    private void showPage(int page) {
        int destination = Math.max(0, Math.min(2, page));
        boolean changed = destination != activePage;
        if (changed && statusView != null && activePage >= 0 && activePage < pageStatus.length) {
            pageStatus[activePage] = statusView.getText().toString();
        }
        activePage = destination;
        if (changed && statusView != null) statusView.setText(pageStatus[activePage]);
        if (scanPanel == null) return;
        if (heroCard != null) heroCard.setVisibility(activePage == 2 ? View.VISIBLE : View.GONE);
        scanPanel.setVisibility(activePage == 0 ? View.VISIBLE : View.GONE);
        printPanel.setVisibility(activePage == 1 ? View.VISIBLE : View.GONE);
        devicePanel.setVisibility(activePage == 2 ? View.VISIBLE : View.GONE);
        Button[] tabs = {scanTabButton, printTabButton, devicesTabButton};
        for (int i = 0; i < tabs.length; i++) {
            boolean selected = i == activePage;
            tabs[i].setBackgroundTintList(ColorStateList.valueOf(selected ? WHITE : 0xFFE7ECF5));
            tabs[i].setTextColor(selected ? PRIMARY : MUTED);
            tabs[i].setTypeface(Typeface.DEFAULT, selected ? Typeface.BOLD : Typeface.NORMAL);
            tabs[i].setContentDescription(tabs[i].getText() + (selected ? ", 선택됨" : ", 선택 가능"));
        }
        if (activePage == 0 && !scanInProgress.get()) showUsbScanHint();
        if (wholePage != null) wholePage.scrollTo(0, 0);
        if (changed && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            LinearLayout shown = activePage == 0 ? scanPanel
                    : activePage == 1 ? printPanel : devicePanel;
            shown.setAlpha(0.88f);
            shown.animate().alpha(1f).setDuration(160L).start();
        }
    }

    private void setScanUiBusy(boolean busy) {
        if (scanProgressCard != null) {
            scanProgressCard.setVisibility(busy ? View.VISIBLE : View.GONE);
            scanProgressCard.setKeepScreenOn(busy);
        }
        if (activePage == 0 && wholePage != null) wholePage.scrollTo(0, 0);
        usbFeeder.setEnabled(!busy);
        updatePermissionButton();
        if (scanProgress != null) scanProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        if (cancelScanButton != null) {
            cancelScanButton.setEnabled(busy);
            cancelScanButton.setVisibility(busy ? View.VISIBLE : View.GONE);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter();
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        filter.addAction(UsbPermissionReceiver.ACTION_RESULT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(usbReceiver, filter);
        }
        receiverRegistered = true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshInventory();
    }

    @Override
    protected void onStop() {
        if (receiverRegistered) {
            unregisterReceiver(usbReceiver);
            receiverRegistered = false;
        }
        super.onStop();
    }

    private boolean refreshInventory() {
        if (usbManager == null) {
            displayedDevices.clear();
            latestReport = "USB Host 서비스를 사용할 수 없습니다.\n";
            reportView.setText(latestReport);
            statusView.setText("USB Host 서비스 없음");
            updateDeviceSpinner();
            return false;
        }

        List<UsbDevice> devices;
        try {
            Map<String, UsbDevice> deviceMap = usbManager.getDeviceList();
            devices = deviceMap == null ? new ArrayList<>() : new ArrayList<>(deviceMap.values());
            Collections.sort(devices, (a, b) -> Integer.compare(a.getDeviceId(), b.getDeviceId()));
        } catch (RuntimeException e) {
            displayedDevices.clear();
            latestReport = "USB 장치 목록을 가져오지 못했습니다: " + e.getClass().getSimpleName();
            reportView.setText(latestReport);
            statusView.setText("장치 검색 실패");
            updateDeviceSpinner();
            return false;
        }
        displayedDevices.clear();
        displayedDevices.addAll(devices);
        // Most resume/USB callbacks do not change the attached device set.
        // Avoid reconstructing spinner and long diagnostic text on every refresh.
        StringBuilder signature = new StringBuilder();
        for (UsbDevice device : devices) {
            signature.append(device.getDeviceId()).append('/')
                    .append(device.getDeviceName()).append('/')
                    .append(safeUsbPermission(device) ? '1' : '0').append(';');
        }
        signature.append("serial=").append(serialCheckbox.isChecked())
                .append(";probe=").append(latestPrinterProbe.hashCode());
        String currentSignature = signature.toString();
        boolean inventoryChanged = !currentSignature.equals(lastInventorySignature);
        lastInventorySignature = currentSignature;
        if (inventoryChanged || pendingAttachedDeviceName != null) updateDeviceSpinner();
        else updatePermissionButton();
        if (inventoryChanged) updateReport(devices);
        updateConnectionStage(devices);

        String status = devices.isEmpty()
                ? "USB 장치 미감지 · Android USB 목록 0개\nOTG·데이터 케이블·프린터 후면 PC 포트를 확인하세요."
                : "USB " + devices.size() + "개 연결 · Android가 장치를 감지했습니다.";
        if (usbHintView != null) usbHintView.setText(devices.isEmpty()
                ? "감지되지 않을 때는 OTG·데이터 케이블·프린터 후면 PC 포트를 확인하세요."
                : "Android가 USB 장치 " + devices.size() + "개를 열거했습니다. 사용할 장치를 선택하세요.");
        if (!notice.isEmpty()) status += "\n" + notice;
        if (!catalogWarning.isEmpty()) status += "\n" + catalogWarning;
        pageStatus[2] = status;
        if (activePage == 2) statusView.setText(status);
        if (activePage == 0 && !scanInProgress.get() && inventoryChanged) showUsbScanHint();
        return true;
    }

    private boolean safeUsbPermission(UsbDevice device) {
        try { return usbManager != null && usbManager.hasPermission(device); }
        catch (RuntimeException ignored) { return false; }
    }

    private void updateConnectionStage(List<UsbDevice> devices) {
        if (connectionStageView == null) return;
        if (devices.isEmpty()) {
            connectionStageView.setBackground(rounded(0xFFFFF4E7, 0, 14));
            connectionStageView.setTextColor(0xFF774310);
            connectionStageView.setText("01  USB 케이블을 연결하세요\n"
                    + "휴대전화 OTG  ·  데이터 케이블  ·  프린터 전원");
            connectionStageView.setContentDescription("연결 단계 1. USB 장치 감지되지 않음.");
            return;
        }
        UsbDevice selected = selectedDevice();
        if (selected == null) selected = devices.get(0);
        boolean granted = false;
        try { granted = usbManager != null && usbManager.hasPermission(selected); }
        catch (RuntimeException ignored) { }
        if (!granted) {
            connectionStageView.setBackground(rounded(0xFFEAF3FF, 0, 14));
            connectionStageView.setTextColor(0xFF184D95);
            connectionStageView.setText("02  USB 접근 권한을 승인하세요\n"
                    + "장치 " + devices.size() + "개 감지 · Android 권한 승인 필요");
            connectionStageView.setContentDescription("연결 단계 2. USB 장치 감지됨, 접근 권한 필요.");
        } else {
            connectionStageView.setBackground(rounded(0xFFE6F7F0, 0, 14));
            connectionStageView.setTextColor(0xFF145C47);
            connectionStageView.setText("03  USB 접근 권한이 승인되었습니다\n"
                    + "프린터·스캐너 프로토콜은 별도로 확인");
            connectionStageView.setContentDescription("연결 단계 3. USB 권한 승인됨. 실제 장치 호환성 확인 필요.");
        }
    }

    private void updateDeviceSpinner() {
        Object oldSelected = deviceSpinner.getSelectedItem();
        String oldName = oldSelected == null ? null : oldSelected.toString();
        List<String> labels = new ArrayList<>();
        for (UsbDevice device : displayedDevices) {
            String product = safeString(device, false);
            String manufacturer = safeString(device, true);
            String friendly = !product.startsWith("(") ? product
                    : !manufacturer.startsWith("(") ? manufacturer + " USB 기기" : "USB 기기";
            labels.add(String.format(Locale.US, "%s  ·  %04X:%04X",
                    friendly, device.getVendorId(), device.getProductId()));
        }
        if (labels.isEmpty()) labels.add("연결된 USB 장치 없음");
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        deviceSpinner.setAdapter(adapter);
        if (pendingAttachedDeviceName != null) {
            for (int i = 0; i < displayedDevices.size(); i++) {
                if (pendingAttachedDeviceName.equals(displayedDevices.get(i).getDeviceName())) {
                    deviceSpinner.setSelection(i);
                    selectedDevicePath = pendingAttachedDeviceName;
                    pendingAttachedDeviceName = null;
                    updatePermissionButton();
                    return;
                }
            }
        }
        if (selectedDevicePath != null) {
            for (int i = 0; i < displayedDevices.size(); i++) {
                if (selectedDevicePath.equals(displayedDevices.get(i).getDeviceName())) {
                    deviceSpinner.setSelection(i);
                    updatePermissionButton();
                    return;
                }
            }
        }
        if (oldName != null) {
            int index = labels.indexOf(oldName);
            if (index >= 0) deviceSpinner.setSelection(index);
        }
        updatePermissionButton();
    }

    private void updatePermissionButton() {
        int index = deviceSpinner.getSelectedItemPosition();
        if (usbManager == null || index < 0 || index >= displayedDevices.size()) {
            permissionButton.setEnabled(false);
            printerProbeButton.setEnabled(false);
            rawPrintButton.setEnabled(false);
            ptpImportButton.setEnabled(false);
            usbScanCard.setVisibility(View.GONE);
            usbEsclButton.setEnabled(false);
            usbCheckButton.setEnabled(false);
            ippPdfButton.setEnabled(false);
            wfPs3PdfButton.setEnabled(false);
            return;
        }
        try {
            UsbDevice device = displayedDevices.get(index);
            boolean hasPermission = usbManager.hasPermission(device);
            UsbPrinterTransport.Selection printer = UsbPrinterTransport.select(device);
            permissionButton.setEnabled(!hasPermission);
            printerProbeButton.setEnabled(hasPermission && printer != null);
            rawPrintButton.setEnabled(hasPermission && printer != null && printer.rawCapable);
            ptpImportButton.setEnabled(hasPermission && PtpUsbTransport.select(device) != null);
            boolean candidate = UsbEsclHttpTransport.supports(device);
            usbScanCard.setVisibility(candidate ? View.VISIBLE : View.GONE);
            usbEsclButton.setEnabled(candidate && hasPermission && !scanInProgress.get());
            usbCheckButton.setEnabled(candidate && !scanInProgress.get());
            usbCheckButton.setText(hasPermission ? "USB 스캔 연결 검사" : "USB 접근 허용");
            ippPdfButton.setEnabled(hasPermission && UsbEsclHttpTransport.supports(device));
            wfPs3PdfButton.setEnabled(hasPermission && printer != null && printer.rawCapable
                    && wfC5390Profile != null);
        } catch (RuntimeException e) {
            permissionButton.setEnabled(false);
            printerProbeButton.setEnabled(false);
            rawPrintButton.setEnabled(false);
            ptpImportButton.setEnabled(false);
            usbScanCard.setVisibility(View.GONE);
            usbEsclButton.setEnabled(false);
            usbCheckButton.setEnabled(false);
            ippPdfButton.setEnabled(false);
            wfPs3PdfButton.setEnabled(false);
        }
    }

    private void requestSelectedDevicePermission() {
        int index = deviceSpinner.getSelectedItemPosition();
        if (usbManager == null || index < 0 || index >= displayedDevices.size()) return;
        UsbDevice device = displayedDevices.get(index);
        try {
            if (usbManager.hasPermission(device)) {
                notice = "이 장치의 USB 접근 권한은 이미 승인되었습니다.";
                refreshInventory();
                return;
            }
            // Android 14+ requires explicit target for mutable PendingIntent.
            Intent callback = new Intent(this, UsbPermissionReceiver.class);
            callback.setAction(UsbPermissionReceiver.ACTION_PERMISSION);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent permissionIntent = PendingIntent.getBroadcast(
                    this, device.getDeviceId(), callback, flags);
            usbManager.requestPermission(device, permissionIntent);
            notice = "선택한 장치의 USB 권한을 요청했습니다. 시스템 대화상자를 확인하세요.";
            statusView.setText(notice);
        } catch (RuntimeException e) {
            notice = "USB 권한 요청 실패: " + e.getClass().getSimpleName();
            statusView.setText(notice);
        }
    }

    private void updateReport(List<UsbDevice> devices) {
        StringBuilder report = new StringBuilder(4096);
        report.append("Galaxy Universal I/O v0.13.3 진단 보고서\n");
        report.append("생성 시각: ").append(timestamp()).append('\n');
        report.append("단말: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        report.append("Android API: ").append(Build.VERSION.SDK_INT).append('\n');
        report.append("USB Host feature: ").append(getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_USB_HOST)).append('\n');
        report.append("USB 프로파일 수: ").append(catalog.size()).append('\n');
        report.append("감지 장치 수: ").append(devices.size()).append("\n\n");
        if (devices.isEmpty()) {
            report.append("연결된 USB 장치가 없습니다.\n");
            report.append("OTG 어댑터, 케이블, 장치·허브 전원을 확인하십시오.\n");
        }
        for (UsbDevice device : devices) {
            try {
                appendDevice(report, device);
            } catch (RuntimeException e) {
                report.append("장치 조회 중 오류: ")
                        .append(e.getClass().getSimpleName()).append('\n');
            }
        }
        report.append("\n[진단 범위 및 개인정보]\n");
        report.append("- 장치 기술자 조회는 자동으로 수행하며, 별도 사용자 명령으로 Printer Class 상태 조회가 가능합니다.\n");
        report.append("- RAW 전송은 명시적으로 선택한 .prn/.pcl/.ps 파일에 한정되며 문서 변환·인쇄 성공을 보장하지 않습니다.\n");
        report.append("- PTP 이미지 입력은 표준 Still Image 장치에서 JPEG 1개를 가져오는 제한적 기능입니다.\n");
        report.append("- Still Image 클래스는 카메라 등을 포함하므로 범용 문서 스캐너 지원의 증거가 아닙니다.\n");
        report.append("- PDF 시스템 인쇄는 설치된 Android Print Service에 의존하며 직접 USB 인쇄가 아닙니다.\n");
        report.append("- eSCL 스캔은 스캐너 기능·JPEG·지원 해상도·지원 원본을 확인한 후 사용자 명령에 따라 수행합니다.\n");
        report.append("- IPP-over-USB 프로토콜 4 장치만 USB eSCL 후보이며 기종별 호환성은 실물 시험이 필요합니다.\n");
        report.append("- PDF는 획득한 JPEG의 재구성 결과이며 OCR/이미지 보정은 지원하지 않습니다.\n");
        report.append("- USB IPP PDF 전송은 application/pdf 지원을 응답한 장치로 제한하며 인쇄 완료는 확인되지 않습니다.\n");
        report.append("- VID/PID와 클래스 정보만으로 호환성 여부를 확정할 수 없습니다.\n");
        report.append("- USB 경로 및 장치 식별정보가 포함됩니다. 외부 공유 시 확인하세요.\n");
        report.append("- 시리얼번호 포함: ").append(serialCheckbox.isChecked() ? "예" : "아니요").append('\n');
        if (!catalogWarning.isEmpty()) report.append("- ").append(catalogWarning).append('\n');
        if (!latestPrinterProbe.isEmpty()) report.append("\n[마지막 프린터 상태 조회]\n")
                .append(latestPrinterProbe).append('\n');
        if (!lastUsbTrace.isEmpty()) report.append("\n[마지막 USB 스캔]\n").append(lastUsbTrace);
        latestReport = report.toString();
        reportView.setText(latestReport);
    }

    private void appendDevice(StringBuilder out, UsbDevice device) {
        int vid = device.getVendorId();
        int pid = device.getProductId();
        out.append("==================================================\n");
        out.append("VID:PID: ").append(String.format(Locale.US, "%04X:%04X", vid, pid)).append('\n');
        out.append("Device ID (일시적): ").append(device.getDeviceId()).append('\n');
        out.append("Device path: ").append(device.getDeviceName()).append('\n');
        out.append("Device class/subclass/protocol: ").append(String.format(Locale.US,
                "%02X/%02X/%02X", device.getDeviceClass(), device.getDeviceSubclass(),
                device.getDeviceProtocol())).append('\n');
        out.append("Manufacturer: ").append(safeString(device, true)).append('\n');
        out.append("Product: ").append(safeString(device, false)).append('\n');
        boolean granted = usbManager.hasPermission(device);
        out.append("Android USB permission: ").append(granted ? "granted" : "not granted")
                .append('\n');
        if (serialCheckbox.isChecked()) {
            String serial = "(권한 없음 또는 미제공)";
            if (granted) {
                try { serial = safe(device.getSerialNumber()); }
                catch (RuntimeException e) { serial = "(접근 실패)"; }
            }
            out.append("Serial number: ").append(serial).append('\n');
        }
        int count = device.getInterfaceCount();
        out.append("Interface count: ").append(count).append('\n');
        int[] classes = new int[count];
        for (int i = 0; i < count; i++) {
            UsbInterface intf = device.getInterface(i);
            classes[i] = intf.getInterfaceClass();
            out.append(String.format(Locale.US,
                    "  Interface %d: id=%d alt=%d class=%02X subclass=%02X protocol=%02X endpoints=%d\n",
                    i, intf.getId(), intf.getAlternateSetting(), intf.getInterfaceClass(),
                    intf.getInterfaceSubclass(), intf.getInterfaceProtocol(), intf.getEndpointCount()));
            for (int e = 0; e < intf.getEndpointCount(); e++) {
                UsbEndpoint endpoint = intf.getEndpoint(e);
                String direction = endpoint.getDirection() == UsbConstants.USB_DIR_IN ? "IN" : "OUT";
                out.append(String.format(Locale.US,
                        "    Endpoint %d: addr=%02X direction=%s type=%s maxPacket=%d interval=%d\n",
                        e, endpoint.getAddress(), direction,
                        UsbDeviceClassifier.endpointTypeName(endpoint.getType()),
                        endpoint.getMaxPacketSize(), endpoint.getInterval()));
            }
        }
        out.append("클래스 분류: ")
                .append(UsbDeviceClassifier.classify(device.getDeviceClass(), classes).description())
                .append('\n');
        UsbProfileCatalog.Entry match = catalog.find(vid, pid);
        if (match == null) {
            out.append("장치별 프로파일: 없음 (기능 호환성 미확인)\n");
        } else {
            out.append("장치별 프로파일: ").append(match.vendor).append(' ')
                    .append(match.model).append(" / category=").append(match.category)
                    .append(" / protocol=").append(match.protocol)
                    .append(" / evidence=").append(match.evidenceLevel)
                    .append(" / notes=").append(match.notes).append('\n');
        }
    }

    private static String safeString(UsbDevice device, boolean manufacturer) {
        try { return safe(manufacturer ? device.getManufacturerName() : device.getProductName()); }
        catch (RuntimeException e) { return "(접근 실패)"; }
    }

    private static String safe(String value) {
        return value == null || value.trim().isEmpty() ? "(미제공)" : value;
    }

    private void createReportDocument() {
        if (latestReport.isEmpty()) refreshInventory();
        exportReport(latestReport);
    }

    private void exportReport(String snapshot) {
        pendingExportReport = snapshot; // Freeze content before the external picker opens.
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TITLE, "GalaxyUniversalIO-v0.13-diagnostics.txt");
        try { startActivityForResult(intent, REQUEST_CREATE_REPORT); }
        catch (RuntimeException e) {
            pendingExportReport = null;
            statusView.setText("문서 저장 선택기를 실행할 수 없습니다.");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_OPEN_IPP_PDF) {
            String path = pendingIppDeviceName;
            int vid = pendingIppVid, pid = pendingIppPid;
            pendingIppDeviceName = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null && path != null)
                confirmUsbIppPdf(data.getData(), path, vid, pid);
            return;
        }
        if (requestCode == REQUEST_OPEN_WF_PS3_PDF) {
            String deviceName = pendingPrintDeviceName;
            int vid = pendingPrintVid, pid = pendingPrintPid;
            pendingPrintDeviceName = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && deviceName != null)
                confirmWfC5390Pdf(data.getData(), deviceName, vid, pid);
            return;
        }
        if (requestCode == REQUEST_SAVE_ESCL_PDF) {
            boolean usb = pendingScanUsb;
            boolean feeder = pendingScanFeeder;
            String host = pendingScanHost, path = pendingScanDevice;
            int vid = pendingScanVid, pid = pendingScanPid;
            pendingScanHost = null;
            pendingScanDevice = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                saveEsclPdf(data.getData(), usb, feeder, host, path, vid, pid);
            return;
        }
        if (requestCode == REQUEST_OPEN_PDF) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null)
                printPdfViaSystem(data.getData());
            return;
        }
        if (requestCode == REQUEST_SAVE_PTP_JPEG) {
            String path = pendingPtpDeviceName;
            int vid = pendingPtpVid, pid = pendingPtpPid;
            pendingPtpDeviceName = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null && path != null)
                savePtpJpeg(data.getData(), path, vid, pid);
            return;
        }
        if (requestCode == REQUEST_OPEN_RAW_JOB) {
            String deviceName = pendingPrintDeviceName;
            int vid = pendingPrintVid;
            int pid = pendingPrintPid;
            pendingPrintDeviceName = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null
                    && deviceName != null) {
                confirmRawPrint(data.getData(), deviceName, vid, pid);
            }
            return;
        }
        if (requestCode != REQUEST_CREATE_REPORT) return;
        String snapshot = pendingExportReport;
        pendingExportReport = null;
        if (resultCode == RESULT_OK && data != null && data.getData() != null && snapshot != null) {
            writeReport(data.getData(), snapshot);
        }
    }

    private UsbDevice selectedDevice() {
        int index = deviceSpinner.getSelectedItemPosition();
        return index < 0 || index >= displayedDevices.size()
                ? null : displayedDevices.get(index);
    }

    private void probeSelectedPrinter() {
        probePrinter(selectedDevice());
    }

    private void probePrinter(UsbDevice device) {
        if (device == null || usbManager == null) return;
        UsbPrinterTransport.Selection sel = UsbPrinterTransport.select(device);
        if (sel == null || !usbManager.hasPermission(device)) {
            statusView.setText("Printer Class 장치와 USB 권한을 확인하세요.");
            return;
        }
        statusView.setText("프린터 상태 읽는 중 (USB 제어 전송)...");
        writer.execute(() -> {
            String result;
            try { result = UsbPrinterTransport.probe(usbManager, device); }
            catch (Exception e) { result = "프린터 상태 조회 실패: " + e.getMessage(); }
            String snapshot = result;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                latestPrinterProbe = String.format(Locale.US, "%04X:%04X / %s\n%s",
                        device.getVendorId(), device.getProductId(), device.getDeviceName(), snapshot);
                refreshInventory();
                statusView.setText(latestPrinterProbe);
                feedbackOutcome(!snapshot.startsWith("프린터 상태 조회 실패:"));
                new AlertDialog.Builder(this).setTitle("USB 프린터 진단 결과")
                        .setMessage(latestPrinterProbe)
                        .setPositiveButton("확인", null).show();
            });
        });
    }

    private void selectRawPrintDocument() {
        UsbDevice device = selectedDevice();
        if (device == null || usbManager == null || !usbManager.hasPermission(device)) return;
        UsbPrinterTransport.Selection printer = UsbPrinterTransport.select(device);
        if (printer == null || !printer.rawCapable) return;
        pendingPrintDeviceName = device.getDeviceName();
        pendingPrintVid = device.getVendorId();
        pendingPrintPid = device.getProductId();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("*/*");
        try { startActivityForResult(picker, REQUEST_OPEN_RAW_JOB); }
        catch (RuntimeException e) {
            pendingPrintDeviceName = null;
            statusView.setText("RAW 파일 선택기를 실행할 수 없습니다.");
        }
    }

    private void checkUsbPrinter() {
        if (!refreshInventory()) {
            new AlertDialog.Builder(this).setTitle("USB 목록 조회 실패")
                    .setMessage(latestReport).setPositiveButton("확인", null).show();
            return;
        }
        if (displayedDevices.isEmpty()) {
            boolean hostSupported = getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST);
            String host = hostSupported ? "Android에 USB 호스트 기능이 등록되어 있습니다."
                    : "Android에 USB 호스트 기능이 등록되어 있지 않습니다.";
            statusView.setText("Android USB 목록 0개 · 연결부터 확인하세요.");
            new AlertDialog.Builder(this).setTitle("USB 장치 미감지")
                    .setMessage(host + " 현재 Android가 보고한 USB 장치는 0개입니다.\n\n"
                            + "1. 전원이 켜진 WF-C5390의 뒷면 PC 연결용 USB 포트에 데이터 케이블을 연결하세요.\n"
                            + "2. 프린터 설정에서 ‘USB를 통한 PC 연결’을 ‘사용’으로 확인하세요.\n"
                            + "3. 같은 OTG 어댑터로 USB 마우스를 연결해 보세요. 마우스도 감지되지 않으면 휴대전화·어댑터 쪽을 먼저 확인하세요. 마우스만 감지되면 프린터 케이블·포트·설정을 확인하세요.")
                    .setNegativeButton("닫기", null)
                    .setPositiveButton("다시 확인", (dialog, which) -> checkUsbPrinter()).show();
            return;
        }
        UsbDevice selected = selectedDevice();
        for (int i = 0; UsbPrinterTransport.select(selected) == null && i < displayedDevices.size(); i++) {
            UsbDevice candidate = displayedDevices.get(i);
            if (UsbPrinterTransport.select(candidate) != null) {
                deviceSpinner.setSelection(i);
                selected = candidate;
            }
        }
        UsbPrinterTransport.Selection printer = UsbPrinterTransport.select(selected);
        if (printer == null) {
            statusView.setText("USB 장치는 감지됐지만 표준 프린터 인터페이스가 없습니다. 장치 · 진단에서 연결 장치를 확인하세요.");
        } else if (!usbManager.hasPermission(selected)) {
            pendingPrinterProbeId = selected.getDeviceId();
            requestSelectedDevicePermission();
        } else if (!printer.rawCapable) {
            statusView.setText("USB 프린터 감지 및 권한 확인 완료. 이 인터페이스에서는 WF-C5390 PS3 직접 전송을 사용할 수 없습니다.");
        } else {
            probeSelectedPrinter();
        }
    }

    private void downloadWfC5390Profile() {
        wfProfileButton.setEnabled(false);
        statusView.setText("Epson WF-C5390 프로파일을 확인하는 중입니다...");
        writer.execute(() -> {
            UsbPrinterProfile loaded = null;
            String message;
            try {
                loaded = UsbPrinterProfile.fetchWfC5390(this);
                message = loaded.model + " / " + loaded.pdl + " / " + loaded.dpi
                        + " dpi 프로파일 적용\n출처: " + loaded.source
                        + "\n선택된 USB 장치가 이 모델인지 확인한 뒤 인쇄하세요.";
            } catch (Exception e) {
                message = "WF-C5390 프로파일을 적용하지 못했습니다: " + e.getMessage();
            }
            UsbPrinterProfile finalProfile = loaded;
            String result = message;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (finalProfile != null) wfC5390Profile = finalProfile;
                wfProfileButton.setEnabled(true);
                updatePermissionButton();
                statusView.setText(result);
            });
        });
    }

    private void chooseWfC5390Pdf() {
        UsbPrinterProfile profile = wfC5390Profile;
        UsbDevice device = selectedDevice();
        if (profile == null) {
            statusView.setText("WF-C5390 설정을 읽지 못했습니다. 온라인 설정 확인을 눌러 주세요.");
            return;
        }
        if (device == null || usbManager == null || !usbManager.hasPermission(device)) {
            statusView.setText("USB 프린터를 연결하고 장치 접근 권한을 허용하세요.");
            return;
        }
        UsbPrinterTransport.Selection printer = UsbPrinterTransport.select(device);
        if (printer == null || !printer.rawCapable) {
            statusView.setText("선택 장치가 USB Printer Class RAW 전송 조건을 만족하지 않습니다.");
            return;
        }
        String product = safeUsbName(device.getProductName());
        String manufacturer = safeUsbName(device.getManufacturerName());
        if (!product.toUpperCase(Locale.ROOT).contains("WF-C5390")
                && !product.equalsIgnoreCase("Unknown")) {
            new AlertDialog.Builder(this).setTitle("연결 모델 확인")
                    .setMessage("USB 장치명: " + manufacturer + " " + product + "\n"
                            + String.format(Locale.US, "VID:PID %04X:%04X\n", device.getVendorId(), device.getProductId())
                            + "프로파일은 Epson WF-C5390용입니다. 연결된 프린터가 맞는지 확인하세요.")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("이 모델이 맞음", (d, w) -> openWfC5390PdfPicker(device))
                    .show();
            return;
        }
        openWfC5390PdfPicker(device);
    }

    private static String safeUsbName(String value) {
        return value == null || value.trim().isEmpty() ? "Unknown" : value.trim();
    }

    private void openWfC5390PdfPicker(UsbDevice device) {
        pendingPrintDeviceName = device.getDeviceName();
        pendingPrintVid = device.getVendorId();
        pendingPrintPid = device.getProductId();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("application/pdf");
        try { startActivityForResult(picker, REQUEST_OPEN_WF_PS3_PDF); }
        catch (RuntimeException e) {
            pendingPrintDeviceName = null;
            statusView.setText("PDF 선택기를 열 수 없습니다.");
        }
    }

    private void confirmWfC5390Pdf(Uri uri, String path, int vid, int pid) {
        UsbPrinterProfile profile = wfC5390Profile;
        UsbDevice device = findMatchingPrinter(path, vid, pid);
        if (profile == null || device == null) {
            statusView.setText("프로파일 또는 USB 권한이 변경되었습니다. 다시 준비하세요.");
            return;
        }
        String product = safeUsbName(device.getProductName());
        String descriptor = product.toUpperCase(Locale.ROOT).contains("WF-C5390")
                ? "USB 제품명에서 WF-C5390을 확인했습니다."
                : "USB 제품명에 WF-C5390이 표시되지 않습니다. 프린터 모델을 직접 확인하세요.";
        new AlertDialog.Builder(this).setTitle("WF-C5390 USB 인쇄 확인")
                .setMessage("PDF를 " + profile.pdl + "으로 변환합니다 (" + profile.dpi + " dpi).\n"
                        + descriptor + "\n최대 " + profile.maxPages + "페이지, 작업 파일 최대 64 MiB.\n"
                        + "USB 전송 완료는 실제 용지 출력 성공을 뜻하지 않습니다.")
                .setNegativeButton("취소", null)
                .setPositiveButton("변환 후 전송", (dialog, which) ->
                        sendWfC5390Pdf(uri, path, vid, pid, profile))
                .show();
    }

    private void sendWfC5390Pdf(Uri uri, String path, int vid, int pid,
                                UsbPrinterProfile profile) {
        statusView.setText("PDF를 PostScript 3으로 변환하는 중입니다...");
        writer.execute(() -> {
            File spool = new File(getCacheDir(), "wf-c5390-" + System.nanoTime() + ".ps");
            String result;
            try {
                long rendered = PdfToPostScript3.render(getContentResolver(), uri, spool, profile);
                UsbDevice device = findMatchingPrinter(path, vid, pid);
                if (device == null) throw new IOException("프린터 연결 또는 권한이 변경되었습니다.");
                long sent = UsbPrinterTransport.sendRawFile(usbManager, device, spool,
                        profile.maxJobBytes);
                result = "USB PS3 전송 완료: " + sent + " bytes (" + rendered
                        + " bytes 변환). 실제 출력·색상·용지 설정을 확인하세요.";
            } catch (Exception e) {
                result = "WF-C5390 USB 인쇄 실패: " + e.getMessage();
            } finally {
                if (spool.exists()) spool.delete();
            }
            String message = result;
            runOnUiThread(() -> {
                if (!isDestroyed()) {
                    statusView.setText(message);
                    feedbackOutcome(message.startsWith("USB PS3 전송 완료:"));
                }
            });
        });
    }

    private String displayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(
                uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) return cursor.getString(column);
            }
        } catch (RuntimeException ignored) { }
        return null;
    }

    private UsbDevice findMatchingPrinter(String path, int vid, int pid) {
        if (usbManager == null || path == null) return null;
        try {
            UsbDevice device = usbManager.getDeviceList().get(path);
            if (device == null || device.getVendorId() != vid || device.getProductId() != pid
                    || !usbManager.hasPermission(device)) return null;
            UsbPrinterTransport.Selection printer = UsbPrinterTransport.select(device);
            return printer != null && printer.rawCapable ? device : null;
        } catch (RuntimeException e) { return null; }
    }

    private void confirmRawPrint(Uri uri, String path, int vid, int pid) {
        String name = displayName(uri);
        if (!UsbPrinterProtocol.isAcceptedRawFilename(name)) {
            statusView.setText(".prn, .pcl, .ps RAW 파일만 허용됩니다. PDF/HWP는 직접 전송할 수 없습니다.");
            return;
        }
        if (findMatchingPrinter(path, vid, pid) == null) {
            statusView.setText("장치 연결 또는 USB 권한이 변경되었습니다. 다시 선택하세요.");
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("RAW 인쇄 전송 확인")
                .setMessage("선택한 파일: " + name + "\n\n인쇄 준비된 프린터 언어(PRN/PCL/PostScript)만 전송합니다. "
                        + "PDF/HWP/JPG 파일은 변환하지 않습니다. 프린터 언어가 일치하지 않으면 무반응·오출력할 수 있으며, "
                        + "USB 전송 완료는 실제 인쇄 성공을 뜻하지 않습니다.\n\n최대 8 MiB. 계속할까요?")
                .setNegativeButton("취소", null)
                .setPositiveButton("전송", (dialog, which) -> sendRawSelected(uri, path, vid, pid))
                .show();
    }

    private void sendRawSelected(Uri uri, String path, int vid, int pid) {
        statusView.setText("RAW 데이터를 검사하는 중...");
        writer.execute(() -> {
            String result;
            try {
                byte[] job;
                try (InputStream input = getContentResolver().openInputStream(uri)) {
                    job = UsbPrinterProtocol.readRawJob(input);
                }
                UsbDevice device = findMatchingPrinter(path, vid, pid);
                if (device == null) throw new IOException("전송 전에 장치 또는 권한이 변경되었습니다.");
                int sent = UsbPrinterTransport.sendRaw(usbManager, device, job);
                result = "USB RAW 전송 완료: " + sent + " bytes (용지 출력 성공 여부는 미확인)";
            } catch (Exception e) {
                result = "RAW 전송 실패: " + e.getMessage();
            }
            String snapshot = result;
            runOnUiThread(() -> {
                if (!isDestroyed()) {
                    statusView.setText(snapshot);
                    feedbackOutcome(snapshot.startsWith("USB RAW 전송 완료:"));
                }
            });
        });
    }

    private void chooseUsbIppPdf() {
        UsbDevice device = selectedDevice();
        if (device == null || usbManager == null || !usbManager.hasPermission(device)
                || !UsbEsclHttpTransport.supports(device)) {
            statusView.setText("USB IPP-over-USB 장치와 사용자 권한이 필요합니다.");
            return;
        }
        pendingIppDeviceName = device.getDeviceName();
        pendingIppVid = device.getVendorId();
        pendingIppPid = device.getProductId();
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("application/pdf");
        try { startActivityForResult(picker, REQUEST_OPEN_IPP_PDF); }
        catch (RuntimeException e) {
            pendingIppDeviceName = null;
            statusView.setText("USB IPP PDF 파일 선택기를 열 수 없습니다.");
        }
    }

    private void confirmUsbIppPdf(Uri uri, String path, int vid, int pid) {
        new AlertDialog.Builder(this)
                .setTitle("USB IPP PDF 직접 전송")
                .setMessage("선택한 PDF를 USB IPP-over-USB 프린터에 전송할 수 있습니다. "
                        + "프린터가 application/pdf 형식을 지원한다고 응답한 경우에만 전송합니다. "
                        + "최대 8 MiB. 용지 출력·품질·페이지 성공 여부는 자동 확인할 수 없습니다. "
                        + "실제 용지가 출력될 수 있습니다. 계속할까요?")
                .setNegativeButton("취소", null)
                .setPositiveButton("전송", (dialog, which) -> sendUsbIppPdf(uri,path,vid,pid))
                .show();
    }

    private void sendUsbIppPdf(Uri uri, String path, int vid, int pid) {
        statusView.setText("USB IPP PDF 준비 및 지원 형식 확인 중...");
        writer.execute(() -> {
            String message;
            try {
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    PdfSpoolPreflight.copy(in, output, () -> Thread.currentThread().isInterrupted());
                }
                byte[] bytes = output.toByteArray();
                if (bytes.length > IppProtocol.MAX_DIRECT_PDF_BYTES)
                    throw new IOException("USB IPP PDF는 8 MiB를 넘을 수 없습니다.");
                if (usbManager == null) throw new IOException("USB manager unavailable");
                UsbDevice device = usbManager.getDeviceList().get(path);
                if (device == null || device.getVendorId() != vid || device.getProductId() != pid
                        || !usbManager.hasPermission(device) || !UsbEsclHttpTransport.supports(device))
                    throw new IOException("IPP USB device disconnected or permission revoked");
                message = UsbIppPdfPrinter.print(usbManager, device, bytes);
            } catch (Exception e) { message = "USB IPP PDF 인쇄 요청 실패: " + e.getMessage(); }
            String finalMessage = message;
            runOnUiThread(() -> {
                if (!isDestroyed()) {
                    statusView.setText(finalMessage);
                    feedbackOutcome(!finalMessage.contains("실패"));
                }
            });
        });
    }

    private void discoverLanScanners() {
        LanEsclDiscovery previous = lanDiscovery;
        lanDiscovery = null;
        if (previous != null) previous.cancel();
        statusView.setText("같은 Wi-Fi의 eSCL 스캐너를 8초 동안 찾습니다.");
        LanEsclDiscovery current = new LanEsclDiscovery(this);
        lanDiscovery = current;
        current.start((scanners, error) -> {
            if (isDestroyed() || lanDiscovery != current) return;
            if (error != null) { statusView.setText(error); return; }
            List<LanEsclDiscovery.Scanner> candidates = new ArrayList<>();
            for (LanEsclDiscovery.Scanner s : scanners) {
                try { new LanEsclTransport(s.address()); candidates.add(s); }
                catch (IOException ignored) { }
            }
            if (candidates.isEmpty()) {
                statusView.setText("eSCL 탐색 후보가 없습니다. 수동 주소 입력을 사용할 수 있습니다.");
                return;
            }
            CharSequence[] labels = new CharSequence[candidates.size()];
            for (int i=0;i<candidates.size();i++) labels[i]=candidates.get(i).toString();
            new AlertDialog.Builder(this).setTitle("발견한 eSCL 후보 선택")
                    .setItems(labels,(dialog,which)->validateDiscoveredScanner(candidates.get(which)))
                    .setNegativeButton("닫기",null).show();
        });
    }

    private void validateDiscoveredScanner(LanEsclDiscovery.Scanner scanner) {
        statusView.setText("선택한 장치의 eSCL 기능을 확인합니다.");
        writer.execute(() -> {
            String result;
            boolean accepted = false;
            try (LanEsclTransport transport = new LanEsclTransport(scanner.address())) {
                EsclProtocol.Capabilities caps = transport.probeCapabilities();
                accepted = true;
                result = "eSCL 스캐너 확인 완료 — "
                        + (caps.platen ? "평판 " : "") + (caps.feeder ? "ADF " : "")
                        + "지원. 주소를 입력란에 채웠습니다.";
            } catch (IOException | RuntimeException e) {
                result = "eSCL 기능 확인 실패. 이 장치는 스캐너로 확인되지 않았습니다.";
            }
            boolean useAddress = accepted;
            String finalResult = result;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (useAddress) lanHostInput.setText(scanner.address());
                statusView.setText(finalResult);
            });
        });
    }

    private void scanStatus(String message) {
        pageStatus[0] = message;
        if (activePage == 0) statusView.setText(message);
    }

    private void showUsbScanHint() {
        if (!lastUsbTrace.isEmpty()) return;
        UsbDevice d = selectedDevice();
        if (d == null) scanStatus("USB 미감지 · 장치 탭에서 연결을 확인하세요.");
        else if (!UsbEsclHttpTransport.supports(d))
            scanStatus("연결된 장치에서 IPP-over-USB 스캔 통신 경로를 찾지 못했습니다. 장치 · 진단을 확인하세요.");
        else scanStatus(safeUsbPermission(d) ? "USB 장치 감지 · 먼저 USB 스캔 연결 검사를 누르세요."
                : "스캔을 시작하려면 USB 접근을 허용하세요.");
    }

    private void inspectUsbScanner() {
        if (scanInProgress.get()) return;
        UsbDevice d = selectedDevice();
        if (d == null || !UsbEsclHttpTransport.supports(d)) {
            scanStatus("장치 · 진단에서 USB 스캔 장치를 선택하세요.");
            return;
        }
        if (!safeUsbPermission(d)) {
            requestSelectedDevicePermission();
            return;
        }
        runScan(null, true, usbFeeder.isChecked(), null, d.getDeviceName(), d.getVendorId(), d.getProductId(), true);
    }

    private void chooseEsclPdfDestination(boolean usb) {
        if (scanInProgress.get()) {
            statusView.setText("스캔이 진행 중입니다. 완료 또는 취소 후 다시 실행하세요.");
            return;
        }
        UsbDevice selected = selectedDevice();
        if (usb) {
            if (selected == null || usbManager == null || !usbManager.hasPermission(selected)
                    || !UsbEsclHttpTransport.supports(selected)) {
                statusView.setText("USB IPP-over-USB/eSCL 장치와 권한이 필요합니다.");
                return;
            }
            pendingScanDevice = selected.getDeviceName();
            pendingScanVid = selected.getVendorId();
            pendingScanPid = selected.getProductId();
        } else {
            pendingScanHost = lanHostInput.getText().toString().trim();
            try { new LanEsclTransport(pendingScanHost); }
            catch (IOException e) { statusView.setText("LAN 주소 오류: " + e.getMessage()); return; }
        }
        pendingScanUsb = usb;
        pendingScanFeeder = usb ? usbFeeder.isChecked() : feederCheck.isChecked();
        if (!usb && !pendingScanHost.startsWith("https://")) {
            new AlertDialog.Builder(this)
                    .setTitle("암호화되지 않은 스캔 연결")
                    .setMessage("현재 LAN eSCL은 HTTP 연결입니다. 스캔한 문서가 Wi-Fi 또는 "
                            + "로컬 네트워크에서 암호화되지 않은 상태로 전송됩니다. "
                            + "신뢰할 수 있는 개인 네트워크에서만 사용하세요. 계속할까요?")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("계속", (dialog, which) -> launchEsclPdfSavePicker())
                    .show();
            return;
        }
        launchEsclPdfSavePicker();
    }

    private void launchEsclPdfSavePicker() {
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.setType("application/pdf");
        save.putExtra(Intent.EXTRA_TITLE, "eSCL-document.pdf");
        try { startActivityForResult(save, REQUEST_SAVE_ESCL_PDF); }
        catch (RuntimeException e) { statusView.setText("PDF 저장 선택기를 열 수 없습니다."); }
    }

    private void cancelActiveScan() {
        if (!scanInProgress.get()) return;
        scanCancellationRequested = true;
        Thread active = scanWorker;
        if (active != null) active.interrupt();
        cancelScanButton.setEnabled(false);
        EsclScanClient.Transport transport = activeScanTransport;
        if (transport != null) {
            try { transport.close(); } catch (Exception ignored) { }
        }
        scanStatus("취소 요청됨 · 연결 종료 및 작업 정리 중");
    }

    private void saveEsclPdf(Uri destination, boolean usb, boolean feeder, String host,
            String path, int vid, int pid) {
        runScan(destination, usb, feeder, host, path, vid, pid, false);
    }

    private void runScan(Uri destination, boolean usb, boolean feeder, String host,
            String path, int vid, int pid, boolean checkOnly) {
        if (!scanInProgress.compareAndSet(false, true)) {
            scanStatus("다른 스캔이 진행 중입니다.");
            return;
        }
        scanCancellationRequested = false;
        setScanUiBusy(true);
        scanStatus(checkOnly ? "스캐너 기능과 급지대 상태를 확인합니다."
                : "스캔 중 · 최대 12장 / 총 32 MiB");
        try {
            writer.execute(() -> {
                scanWorker = Thread.currentThread();
                String outcome;
                boolean completed = false;
                UsbEsclHttpTransport.Trace trace = usb ? new UsbEsclHttpTransport.Trace(checkOnly) : null;
                long startNanos = System.nanoTime();
                try {
                    if (scanCancellationRequested) throw new IOException("스캔 취소됨");
                    try (EsclScanClient.Transport transport = openScannerTransport(usb, host, path, vid, pid,
                            Boolean.valueOf(feeder), trace)) {
                        activeScanTransport = transport;
                        if (scanCancellationRequested) throw new IOException("스캔 취소됨");
                        if (checkOnly) {
                            EsclProtocol.Capabilities caps = ((UsbEsclHttpTransport) transport).preflight();
                            outcome = "USB 스캔 기능 응답 확인\n"
                                    + (trace.descriptorHint().isEmpty() ? "" : trace.descriptorHint() + "\n")
                                    + (caps.feeder ? "자동 급지 · " + caps.source(true).dpi + " dpi · "
                                            + caps.source(true).format : "호환되는 자동 급지 설정 없음")
                                    + (caps.platen ? "\n평판 사용 가능" : "")
                                    + (trace.adfMessage().isEmpty() ? "\n급지대 상태 미확인" : "\n" + trace.adfMessage())
                                    + "\n실제 급지와 이미지 수신은 PDF 저장을 눌러 확인하세요.";
                        } else {
                            List<byte[]> pages = EsclScanClient.scan(transport, feeder, usb && feeder, count ->
                                runOnUiThread(() -> { if (!isDestroyed() && !scanCancellationRequested)
                                    scanStatus("문서 스캔 · " + count + "페이지 수신"); }));
                            if (scanCancellationRequested || Thread.currentThread().isInterrupted())
                                throw new IOException("스캔 취소됨");
                            if (trace != null) trace.writingPdf(pages.size());
                            long bytes = StagedPdfExport.write(getCacheDir(),
                                    sink -> ScannedPdfWriter.write(pages, sink),
                                    () -> getContentResolver().openOutputStream(destination, "wt"));
                            outcome = "PDF 저장 완료 · " + pages.size() + "페이지 / "
                                    + bytes + " bytes / " + ((System.nanoTime() - startNanos) / 100_000_000L) / 10.0 + "초";
                        }
                        completed = true;
                    }
                } catch (Exception e) {
                    completed = false;
                    outcome = scanCancellationRequested || Thread.currentThread().isInterrupted()
                            ? "스캔 취소됨" + (checkOnly ? "" : " · 저장 위치에 빈 파일이 남을 수 있습니다.")
                            : usb ? usbFailure(trace, e, checkOnly)
                            : "eSCL 스캔 실패 · " + e.getMessage();
                } finally {
                    activeScanTransport = null;
                    scanWorker = null;
                }
                boolean cancelled = scanCancellationRequested && !completed;
                boolean success = completed && !(scanCancellationRequested && checkOnly);
                String result = scanCancellationRequested && checkOnly ? "연결 검사 취소됨" : outcome;
                String snapshot = usb ? trace.report(vid, pid, checkOnly ? "CHECK" : feeder ? "ADF" : "PLATEN",
                        success ? "OK" : scanCancellationRequested ? "CANCEL" : "FAIL") : "";
                runOnUiThread(() -> {
                    scanInProgress.set(false);
                    if (isDestroyed()) return;
                    setScanUiBusy(false);
                    scanStatus(result);
                    if (usb) {
                        lastUsbTrace = snapshot;
                        updateReport(displayedDevices);
                    }
                    if (!cancelled && !scanCancellationRequested) {
                        feedbackOutcome(success);
                        if (usb && (!success || checkOnly) && activePage == 0 && !isFinishing()) {
                            new AlertDialog.Builder(this)
                                    .setTitle(checkOnly ? "USB 스캔 연결 검사" : "USB 스캔 실패")
                                    .setMessage(result)
                                    .setPositiveButton("확인", null)
                                    .setNegativeButton("진단 저장", (dialog, which) -> exportReport(snapshot))
                                    .show();
                        }
                    }
                });
            });
        } catch (RuntimeException rejected) {
            scanInProgress.set(false);
            setScanUiBusy(false);
            scanStatus("스캔 작업을 시작할 수 없습니다.");
        }
    }

    private String usbFailure(UsbEsclHttpTransport.Trace trace, Exception error, boolean checkOnly) {
        String step = trace.lastStep();
        String help;
        String message = error.getMessage();
        if (message != null && message.startsWith("ADF contains more")) help = "12장 이하로 나눠 스캔하세요.";
        else if (message != null && (message.contains("32MiB") || message.contains("size limit")))
            help = "스캔 용량 제한을 넘었습니다. 원본 수를 줄여 주세요.";
        else if (step.contains("PDF 저장")) help = "저장 공간과 저장 위치 접근 권한을 확인하세요.";
        else if (step.contains("인터페이스 확보")) help = "다른 인쇄·스캔 앱을 종료한 뒤 다시 연결하세요.";
        else if (step.contains("HTTP 503")) help = "복합기가 사용 중입니다. 기존 작업이 끝난 뒤 검사하세요.";
        else if (step.contains("HTTP 401") || step.contains("HTTP 403"))
            help = "복합기가 접근을 거절했습니다. 복합기 스캔 권한과 인증 설정을 확인하세요.";
        else if (step.contains("스캔 기능 조회") && step.contains("HTTP 404"))
            help = "복합기에서 표준 USB 스캔 경로를 찾지 못했습니다. 진단 기록을 저장해 주세요.";
        else if (step.contains("스캔 기능 XML 해석"))
            help = "복합기가 응답했지만 앱에서 해석 가능한 스캔 설정을 찾지 못했습니다.";
        else if (step.contains("스캔 기능 조회")) help = "스캐너 기능 응답을 확인하지 못했습니다. 복합기를 깨운 뒤 다시 검사하세요.";
        else if (step.contains("자동 급지 설정 없음")) help = "자동 급지 고속 모드를 끄고 평판을 검사하세요.";
        else if (step.contains("평판 설정 없음")) help = "자동 급지 고속 모드를 켜고 연결을 검사하세요.";
        else help = "복합기 화면의 작업 상태와 급지대를 확인하세요.";
        return step + (trace.descriptorHint().isEmpty() ? "" : "\n" + trace.descriptorHint()) + "\n" + help + (checkOnly ? "" : "\n저장 위치에 빈 파일이 남을 수 있습니다.")
                + "\n진단 저장에는 문서 내용과 일련번호가 포함되지 않습니다.";
    }

    private EsclScanClient.Transport openScannerTransport(boolean usb, String host,
            String path, int vid, int pid, Boolean feeder, UsbEsclHttpTransport.Trace trace) throws IOException {
        if (!usb) return new LanEsclTransport(host);
        if (usbManager == null || path == null) throw new IOException("USB scanner not selected");
        UsbDevice device = usbManager.getDeviceList().get(path);
        if (device == null || device.getVendorId() != vid || device.getProductId() != pid
                || !usbManager.hasPermission(device) || !UsbEsclHttpTransport.supports(device))
            throw new IOException("USB scanner disconnected or permission revoked");
        return UsbEsclHttpTransport.openScanner(usbManager, device, feeder, trace);
    }

    private void choosePdfForSystemPrint() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        picker.addCategory(Intent.CATEGORY_OPENABLE);
        picker.setType("application/pdf");
        try { startActivityForResult(picker, REQUEST_OPEN_PDF); }
        catch (RuntimeException e) { statusView.setText("PDF 선택기를 열 수 없습니다."); }
    }

    private void openPrintSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_PRINT_SETTINGS));
        } catch (RuntimeException e) {
            statusView.setText("Android 인쇄 서비스 설정을 열 수 없습니다.");
        }
    }

    private void printPdfViaSystem(Uri uri) {
        try {
            PrintManager printer = (PrintManager) getSystemService(Context.PRINT_SERVICE);
            if (printer == null) throw new IllegalStateException("PrintManager 없음");
            printer.print("Galaxy Universal I/O - PDF",
                    new AndroidPdfPrintAdapter(this, uri), new PrintAttributes.Builder().build());
            statusView.setText("Android 인쇄 대화상자를 열었습니다. 출력 여부는 인쇄 서비스에서 확인하세요.");
        } catch (RuntimeException e) {
            statusView.setText("Android 시스템 인쇄를 시작하지 못했습니다: " + e.getClass().getSimpleName());
        }
    }

    private void choosePtpJpegDestination() {
        UsbDevice selected = selectedDevice();
        if (selected == null || usbManager == null || !usbManager.hasPermission(selected)
                || PtpUsbTransport.select(selected) == null) return;
        pendingPtpDeviceName = selected.getDeviceName();
        pendingPtpVid = selected.getVendorId();
        pendingPtpPid = selected.getProductId();
        Intent save = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        save.addCategory(Intent.CATEGORY_OPENABLE);
        save.setType("image/jpeg");
        save.putExtra(Intent.EXTRA_TITLE, "PTP-import.jpg");
        try { startActivityForResult(save, REQUEST_SAVE_PTP_JPEG); }
        catch (RuntimeException e) {
            pendingPtpDeviceName = null;
            statusView.setText("JPEG 저장 선택기를 열 수 없습니다.");
        }
    }

    private void savePtpJpeg(Uri uri, String path, int vid, int pid) {
        statusView.setText("PTP JPEG 입력을 수행하는 중...");
        writer.execute(() -> {
            String result;
            try {
                UsbDevice device = usbManager.getDeviceList().get(path);
                if (device == null || device.getVendorId() != vid || device.getProductId() != pid
                        || !usbManager.hasPermission(device))
                    throw new IOException("PTP 장치 연결 또는 권한 변경");
                byte[] image = PtpUsbTransport.importFirstJpeg(usbManager, device);
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("이미지 저장 스트림이 없습니다.");
                    out.write(image);
                    out.flush();
                }
                result = "PTP JPEG 저장 완료: " + image.length + " bytes";
            } catch (Exception e) {
                result = "PTP JPEG 입력 실패: " + e.getMessage();
            }
            String snapshot = result;
            runOnUiThread(() -> { if (!isDestroyed()) statusView.setText(snapshot); });
        });
    }

    private void writeReport(Uri uri, String content) {
        writer.execute(() -> {
            String result;
            try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("출력 스트림을 열 수 없습니다.");
                output.write(content.getBytes(StandardCharsets.UTF_8));
                output.flush();
                result = "TXT 보고서 저장 완료";
            } catch (Exception e) {
                result = "보고서 저장 실패: " + e.getClass().getSimpleName();
            }
            String message = result;
            runOnUiThread(() -> { if (!isDestroyed()) statusView.setText(message); });
        });
    }

    private String timestamp() {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.KOREA).format(new Date());
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putString(STATE_EXPORT_SNAPSHOT, pendingExportReport);
        outState.putString("lastUsbTrace", lastUsbTrace);
        outState.putBoolean("usbFeeder", usbFeeder.isChecked());
        outState.putBoolean(STATE_SERIAL, serialCheckbox.isChecked());
        outState.putInt(STATE_PAGE, activePage);
        outState.putBoolean(STATE_SHOW_REPORT, reportExpanded);
        outState.putString(STATE_SELECTED_USB, selectedDevicePath);
        if (statusView != null) pageStatus[activePage] = statusView.getText().toString();
        outState.putString(STATE_STATUS_SCAN, pageStatus[0]);
        outState.putString(STATE_STATUS_PRINT, pageStatus[1]);
        outState.putString(STATE_STATUS_DEVICES, pageStatus[2]);
        outState.putString(STATE_LAN_ADDRESS, lanHostInput.getText().toString());
        outState.putBoolean(STATE_FEEDER_SELECTED, feederCheck.isChecked());
        outState.putString(STATE_PRINT_DEVICE_NAME, pendingPrintDeviceName);
        outState.putInt(STATE_PRINT_VID, pendingPrintVid);
        outState.putInt(STATE_PRINT_PID, pendingPrintPid);
        outState.putString(STATE_PTP_DEVICE_NAME, pendingPtpDeviceName);
        outState.putInt(STATE_PTP_VID, pendingPtpVid);
        outState.putInt(STATE_PTP_PID, pendingPtpPid);
        outState.putString(STATE_SCAN_HOST, pendingScanHost);
        outState.putString(STATE_SCAN_DEVICE, pendingScanDevice);
        outState.putInt(STATE_SCAN_VID, pendingScanVid);
        outState.putInt(STATE_SCAN_PID, pendingScanPid);
        outState.putBoolean(STATE_SCAN_USB, pendingScanUsb);
        outState.putBoolean(STATE_SCAN_FEEDER, pendingScanFeeder);
        outState.putString(STATE_IPP_DEVICE_NAME, pendingIppDeviceName);
        outState.putInt(STATE_IPP_VID, pendingIppVid);
        outState.putInt(STATE_IPP_PID, pendingIppPid);
        super.onSaveInstanceState(outState);
    }

    @Override
    protected void onDestroy() {
        if (lanDiscovery != null) lanDiscovery.cancel();
        scanCancellationRequested = true;
        Thread active = scanWorker;
        if (active != null) active.interrupt();
        EsclScanClient.Transport transport = activeScanTransport;
        if (transport != null) try { transport.close(); } catch (Exception ignored) { }
        writer.shutdownNow();
        if (feedbackTone != null) {
            try { feedbackTone.release(); } catch (RuntimeException ignored) { }
            feedbackTone = null;
        }
        super.onDestroy();
    }
}
