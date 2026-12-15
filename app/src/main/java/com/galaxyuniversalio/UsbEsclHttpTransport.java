package com.galaxyuniversalio;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Direct eSCL HTTP/1.1 over USB Printer Class=7/SubClass=1/Protocol=4.
 *  Bounded wire parser supports fixed-length and chunked responses.
 *  Not a general-purpose ipp-usb proxy or a guarantee of device interoperability.
 */
public final class UsbEsclHttpTransport implements EsclScanClient.Transport {
    private static final int TIMEOUT_MS = 90000;
    private volatile UsbDeviceConnection connection;
    private final Object lifecycle = new Object();
    private final UsbManager manager;
    private final UsbDevice device;
    private final Trace trace;
    private boolean reconnect;

    /** Record only locally defined events, counters and HTTP codes. No raw
     * response, URL, file name, device serial or exception message is included. */
    public static final class Trace {
        private final long start = System.nanoTime();
        private final StringBuilder events = new StringBuilder();
        private String phase = "USB 권한 및 장치 확인";
        private String adf = "";
        private int status;
        private final boolean inspect;
        private boolean descriptorChecked;
        private int basicCaps = -1;
        public Trace() { this(false); }
        public Trace(boolean inspect) { this.inspect = inspect; }
        public String descriptorHint() {
            if (basicCaps < 0) return "";
            return (basicCaps & 2) != 0 ? "USB 장치 정보에 스캔 기능 표시됨"
                    : "USB 장치 정보에 스캔 기능 표시 없음";
        }
        private void event(String text) {
            if (events.length() > 7500) events.delete(0, events.indexOf("\n", 1500) + 1);
            events.append((System.nanoTime() - start) / 1_000_000L).append("ms ").append(text).append('\n');
        }
        private void step(String name) { phase = name; status = 0; event(name); }
        public void writingPdf(int pages) { step("PDF 저장"); event("pages=" + pages); }
        public String lastStep() {
            return phase + (status == 0 ? "" : " · HTTP " + status)
                    + (adf.isEmpty() ? "" : "\n" + adf);
        }
        public String report(int vid, int pid, String mode, String result) {
            return String.format(Locale.US, "Galaxy Universal I/O 0.13.3 USB %04X:%04X %s\n",
                    vid, pid, mode) + events + result + " · " + lastStep() + "\n";
        }
        private void adfStatus(byte[] body) {
            String xml = new String(body, StandardCharsets.UTF_8);
            String[] values = {"Empty", "Jam", "DoorOpen", "Loaded", "Processing"};
            String[] labels = {"급지대에 원본이 감지되지 않습니다.", "급지대 용지 걸림을 확인하세요.",
                    "급지대 덮개를 닫아 주세요.", "급지대에 원본이 있습니다.", "급지대가 작동 중입니다."};
            for (int i = 0; i < values.length; i++) {
                if (xml.contains(">ScannerAdf" + values[i] + "<")) {
                    adf = labels[i];
                    event("ADF=" + values[i]);
                    return;
                }
            }
        }
        public String adfMessage() { return adf; }
    }
    private final UsbInterface usbInterface;
    private final UsbEndpoint in;
    private final UsbEndpoint out;
    private final byte[] input = new byte[8192];
    private int transferTimeout = TIMEOUT_MS;
    private EsclScanClient.Reply capabilitiesReply;
    private int begin = 0;
    private int end = 0;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private UsbEsclHttpTransport(UsbManager manager, UsbDevice device, UsbInterface intf,
            UsbEndpoint in, UsbEndpoint out, Trace trace) {
        this.manager = manager;
        this.device = device;
        this.usbInterface = intf;
        this.in = in;
        this.out = out;
        this.trace = trace;
    }

    private void event(String name) { if (trace != null) trace.event(name); }
    private void step(String name) { if (trace != null) trace.step(name); }

    public static boolean supports(UsbDevice device) {
        if (device == null) return false;
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface iface = device.getInterface(i);
            if (iface.getInterfaceClass() != 7 || iface.getInterfaceSubclass() != 1
                    || iface.getInterfaceProtocol() != 4) continue;
            if (endpoints(iface) != null) return true;
        }
        return false;
    }

    private static UsbEndpoint[] endpoints(UsbInterface iface) {
        UsbEndpoint in = null, out = null;
        for (int j = 0; j < iface.getEndpointCount(); j++) {
            UsbEndpoint e = iface.getEndpoint(j);
            if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (e.getDirection() == UsbConstants.USB_DIR_IN) in = e;
            if (e.getDirection() == UsbConstants.USB_DIR_OUT) out = e;
        }
        return (in != null && out != null) ? new UsbEndpoint[] {in, out} : null;
    }

    public static UsbEsclHttpTransport open(UsbManager manager, UsbDevice device) throws IOException {
        return openSession(manager, device, null, null);
    }

    public static UsbEsclHttpTransport openScanner(UsbManager manager, UsbDevice device) throws IOException {
        return openScanner(manager, device, null, new Trace());
    }

    /** A specific source must be confirmed on the selected interface, both
     * during inspection and when starting an actual job. */
    public static UsbEsclHttpTransport openScanner(UsbManager manager, UsbDevice device,
            Boolean feeder, Trace trace) throws IOException {
        return openSession(manager, device, feeder, trace == null ? new Trace() : trace);
    }

    private static UsbEsclHttpTransport openSession(UsbManager manager, UsbDevice device,
            Boolean feeder, Trace trace) throws IOException {
        if (manager == null || device == null || !manager.hasPermission(device))
            throw new IOException("USB scanner permission missing");
        StringBuilder failures = new StringBuilder();
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface iface = device.getInterface(i);
            if (iface.getInterfaceClass() != 7 || iface.getInterfaceSubclass() != 1
                    || iface.getInterfaceProtocol() != 4) continue;
            UsbEndpoint[] eps = endpoints(iface);
            if (eps == null) continue;
            UsbEsclHttpTransport t = new UsbEsclHttpTransport(manager, device, iface, eps[0], eps[1], trace);
            try {
                t.connect();
                if (trace != null) {
                    if (trace.inspect && !trace.descriptorChecked) t.inspectDescriptor();
                    EsclScanClient.Reply reply = t.readCapabilities();
                    if (reply.status == 503) {
                        // A waking device can be temporarily busy. Only a framed, explicitly
                        // rejected read-only capabilities request may be retried.
                        t.event("busy; retry capabilities once");
                        try { Thread.sleep(750L); }
                        catch (InterruptedException ex) {
                            Thread.currentThread().interrupt();
                            throw new IOException("Inspection interrupted", ex);
                        }
                        reply = t.readCapabilities();
                    }
                    if (reply.status != 200) throw new IOException("ScannerCapabilities HTTP " + reply.status);
                    t.step("스캔 기능 XML 해석");
                    EsclProtocol.Capabilities caps = EsclProtocol.parseCapabilities(reply.body, true);
                    t.event("flatbed=" + caps.platen + " adf=" + caps.feeder
                            + (caps.feeder ? " fastDpi=" + caps.source(true).dpi : ""));
                    if (feeder != null && caps.source(feeder) == null) {
                        t.step(feeder ? "호환되는 자동 급지 설정 없음" : "호환되는 평판 설정 없음");
                        throw new IOException("Requested source unavailable");
                    }
                    t.capabilitiesReply = reply;
                    t.transferTimeout = TIMEOUT_MS;
                }
                return t;
            } catch (IOException | RuntimeException e) {
                t.close();
                if (Thread.currentThread().isInterrupted()) throw new IOException("USB scan cancelled", e);
                t.event("probe failed");
                failures.append(" [id=").append(iface.getId()).append(" alt=")
                        .append(iface.getAlternateSetting()).append("] ").append(e.getMessage());
            }
        }
        throw new IOException("USB IPP interface unavailable" + failures);
    }

    private EsclScanClient.Reply readCapabilities() throws IOException {
        return exchange("GET", "/eSCL/ScannerCapabilities", null, null, EsclProtocol.MAX_XML_BYTES);
    }

    // IPP-over-USB 1.0 section 4.3, class-specific Device Info Descriptor.
    // Some firmware omits it. Always require a real eSCL response and never
    // reject a working scanner based on this advisory bitfield.
    private void inspectDescriptor() throws IOException {
        trace.descriptorChecked = true;
        byte[] info = new byte[256];
        UsbDeviceConnection c = active();
        try {
            int n = c.controlTransfer(0x80, 6, 0x2100, 0, info, info.length, 1200);
            if (n >= 10 && (info[0] & 255) >= 10 && (info[0] & 255) <= n && info[1] == 0x21
                    && info[2] == 1 && info[3] != 0 && info[4] == 0 && info[5] == 4) {
                int bits = (info[6] & 255) | ((info[7] & 255) << 8);
                if (bits != 0) trace.basicCaps = bits;
            }
        } catch (RuntimeException ignored) { }
        event(trace.basicCaps < 0 ? "USB basic caps unavailable"
                : "USB basic caps=" + Integer.toHexString(trace.basicCaps)
                        + " scanBit=" + ((trace.basicCaps & 2) != 0));
    }

    private void connect() throws IOException {
        if (closed.get() || Thread.currentThread().isInterrupted()) throw new IOException("USB cancelled");
        step("USB 연결 " + usbInterface.getId() + "/" + usbInterface.getAlternateSetting());
        if (!manager.hasPermission(device)) throw new IOException("USB permission lost");
        UsbDeviceConnection next = manager.openDevice(device);
        if (next == null) throw new IOException("Cannot open USB scanner");
        boolean claimed = false, attached = false;
        try {
            step("USB 인터페이스 확보");
            claimed = next.claimInterface(usbInterface, false);
            if (!claimed && trace != null) {
                event("retry claim with kernel driver detach");
                claimed = next.claimInterface(usbInterface, true);
            }
            if (!claimed) throw new IOException("Cannot claim IPP-over-USB interface");
            if (usbInterface.getAlternateSetting() != 0) {
                step("USB 스캔 통신 모드 전환");
                if (!next.setInterface(usbInterface)) throw new IOException("Cannot select IPP-over-USB mode");
            }
            synchronized (lifecycle) {
                if (closed.get() || Thread.currentThread().isInterrupted()) throw new IOException("USB cancelled");
                connection = next;
                attached = true;
                reconnect = false;
            }
        } finally {
            if (!attached) {
                if (claimed) try { next.releaseInterface(usbInterface); } catch (RuntimeException ignored) { }
                next.close();
            }
        }
    }

    public EsclProtocol.Capabilities preflight() throws IOException {
        if (capabilitiesReply == null || trace == null) throw new IOException("Missing capabilities");
        EsclProtocol.Capabilities caps = EsclProtocol.parseCapabilities(capabilitiesReply.body, true);
        diagnoseRejection(); // Optional read-only ScannerStatus. Never start a scan here.
        return caps;
    }

    @Override public void diagnoseRejection() {
        if (trace == null || closed.get() || Thread.currentThread().isInterrupted()) return;
        String original = trace.phase;
        int code = trace.status;
        try {
            EsclScanClient.Reply r = exchange("GET", "/eSCL/ScannerStatus", null, null, EsclProtocol.MAX_XML_BYTES);
            if (r.status == 200) trace.adfStatus(r.body);
        } catch (IOException | RuntimeException ignored) { event("status unavailable"); }
        finally { trace.phase = original; trace.status = code; }
    }

    @Override public String jobPath(String location) throws IOException {
        step("스캔 작업 경로 확인");
        return EsclProtocol.usbJobPath(location);
    }
    @Override public boolean paceFeeder() { return trace != null && device.getVendorId() == 0x04f9; }

    @Override public String origin() { return "http://localhost"; }

    @Override public synchronized EsclScanClient.Reply exchange(String method, String path,
            String mediaType, byte[] body, int limit) throws IOException {
        if (closed.get()) throw new IOException("USB scanner is closed");
        UsbHttpRequestPolicy.validate(method, path, mediaType, body, limit);
        if (trace != null && trace.inspect && !("GET".equals(method)
                && ("/eSCL/ScannerCapabilities".equals(path) || "/eSCL/ScannerStatus".equals(path))))
            throw new IOException("Inspection is read-only");
        if (capabilitiesReply != null) {
            EsclScanClient.Reply cached = capabilitiesReply;
            capabilitiesReply = null;
            if ("GET".equals(method) && "/eSCL/ScannerCapabilities".equals(path)
                    && cached.body.length <= limit) return cached;
        }
        boolean cleanup = "DELETE".equals(method);
        String prior = trace == null ? "" : trace.phase;
        int priorCode = trace == null ? 0 : trace.status;
        if (reconnect) {
            event("reopen same interface");
            try { connect(); }
            catch (IOException | RuntimeException e) {
                close();
                if (cleanup && trace != null) { trace.phase = prior; trace.status = priorCode; }
                throw e;
            }
        }
        String command = cleanup ? "작업 정리" : "POST".equals(method) ? "스캔 시작 요청"
                : path.endsWith("/NextDocument") ? "스캔 이미지 수신"
                : path.endsWith("/ScannerStatus") ? "급지대 상태 확인" : "스캔 기능 조회";
        if (trace != null) {
            transferTimeout = cleanup ? 2500 : path.endsWith("/ScannerStatus") ? 4000
                    : path.endsWith("/ScannerCapabilities") ? 10000
                    : path.endsWith("/NextDocument") ? TIMEOUT_MS : 20000;
        }
        StringBuilder req = new StringBuilder();
        req.append(method).append(' ').append(path).append(" HTTP/1.1\r\n")
                .append("Host: localhost\r\n")
                .append("Accept: image/jpeg, image/png, text/xml, application/xml, application/ipp\r\n")
                .append("Connection: keep-alive\r\n");
        if (body != null) {
            if (body.length > 10 * 1024 * 1024 || mediaType == null)
                throw new IOException("Oversized or untyped request");
            req.append("Content-Type: ").append(mediaType).append("\r\n")
                    .append("Content-Length: ").append(body.length).append("\r\n");
        } else if ("POST".equals(method)) req.append("Content-Length: 0\r\n");
        req.append("\r\n");
        byte[] header = req.toString().getBytes(StandardCharsets.US_ASCII);
        // Once a write begins, an IOException can leave the reply stream at an
        // unknown offset. Never reuse that USB connection for another command.
        try {
            step(command + " · 송신");
            if (trace != null && body != null && header.length + body.length <= 8192) {
                byte[] message = java.util.Arrays.copyOf(header, header.length + body.length);
                System.arraycopy(body, 0, message, header.length, body.length);
                send(message);
            } else {
                send(header);
                if (body != null) send(body);
            }
            step(command + " · 응답 대기");
            byte[] rawHead = readHeaders();
            step(command + " · 응답 해석");
            UsbHttpResponseHeaders head;
            try { head = UsbHttpResponseHeaders.parse(rawHead); }
            catch (IOException badHeader) {
                String line = new String(rawHead, 0, Math.min(rawHead.length, 12), StandardCharsets.US_ASCII);
                if (line.matches("HTTP/1\\.[01] [0-9]{3}") && trace != null) {
                    trace.status = Integer.parseInt(line.substring(9));
                    event("invalid framing HTTP " + trace.status);
                }
                throw badHeader;
            }
            if (trace != null) {
                trace.status = head.status;
                event("HTTP " + head.status + (head.connectionClose ? " close" : ""));
            }
            if (trace != null) trace.phase = command + " · 데이터 수신";
            byte[] content;
            if (head.noBody) content = new byte[0];
            else if (head.chunked) content = readChunked(limit);
            else content = readExact(head.contentLength, limit);
            EsclScanClient.Reply result = new EsclScanClient.Reply(
                    head.status, head.location, head.mediaType, content);
            event("received bytes=" + content.length);
            if (head.connectionClose) {
                if (trace == null) close();
                else {
                    if (begin != end) throw new IOException("Unexpected bytes after closed USB response");
                    disconnect();
                    reconnect = true; // Reopen only for the next command. Never replay POST or GET.
                }
            }
            return result;
        } catch (IOException | RuntimeException failure) {
            try { close(); } catch (RuntimeException ignored) { }
            event("exchange failed");
            throw failure;
        } finally {
            if (cleanup && trace != null) { trace.phase = prior; trace.status = priorCode; }
        }
    }

    private UsbDeviceConnection active() throws IOException {
        UsbDeviceConnection c = connection;
        if (c == null || closed.get() || Thread.currentThread().isInterrupted())
            throw new IOException("USB scanner is closed");
        return c;
    }

    private void send(byte[] bytes) throws IOException {
        int off = 0;
        while (off < bytes.length) {
            int n = active().bulkTransfer(out, bytes, off, Math.min(8192, bytes.length - off), transferTimeout);
            if (n <= 0) {
                event("bulk OUT failed");
                throw new IOException("USB Bulk OUT failed");
            }
            off += n;
        }
    }

    private void fill() throws IOException {
        for (int empty = 0; begin == end; empty++) {
            int n = active().bulkTransfer(in, input, 0, input.length, transferTimeout);
            if (n < 0 || (n == 0 && empty >= 3)) {
                event("bulk IN failed or timed out");
                throw new IOException("USB Bulk IN failed or timed out");
            }
            if (n == 0) { event("zero-length packet"); continue; }
            begin = 0;
            end = n;
        }
    }

    private int readByte() throws IOException {
        fill();
        return input[begin++] & 255;
    }

    private byte[] readHeaders() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int progress = 0;
        while (out.size() < 16384) {
            int b = readByte();
            out.write(b);
            progress = (progress == 0 && b == '\r') || (progress == 2 && b == '\r')
                    ? progress + 1 : (progress == 1 || progress == 3) && b == '\n'
                    ? progress + 1 : b == '\r' ? 1 : 0;
            if (progress == 4) return out.toByteArray();
        }
        throw new IOException("Oversized USB HTTP response headers");
    }

    private byte[] readExact(int size, int limit) throws IOException {
        if (size > limit) throw new IOException("USB scan exceeds response size limit");
        byte[] bytes = new byte[size];
        for (int offset = 0; offset < size;) {
            fill();
            int count = Math.min(end - begin, size - offset);
            System.arraycopy(input, begin, bytes, offset, count);
            begin += count;
            offset += count;
        }
        return bytes;
    }

    private String readLine() throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (line.size() < 512) {
            int c = readByte();
            if (c == '\r') {
                if (readByte() != '\n') throw new IOException("Malformed USB chunk line");
                return line.toString("US-ASCII");
            }
            line.write(c);
        }
        throw new IOException("Oversized USB chunk line");
    }

    private byte[] readChunked(int limit) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        int chunks = 0;
        while (++chunks < 10000) {
            String line = readLine();
            int semi = line.indexOf(';');
            String raw = (semi < 0 ? line : line.substring(0, semi)).trim();
            long size;
            try { size = Long.parseLong(raw, 16); }
            catch (NumberFormatException e) { throw new IOException("Bad USB HTTP chunk size", e); }
            if (size < 0 || size > limit - result.size())
                throw new IOException("USB scan chunks exceed response size limit");
            if (size == 0) {
                for (int t = 0; t < 16; t++) {
                    String trailer = readLine();
                    if (trailer.isEmpty()) return result.toByteArray();
                    UsbHttpResponseHeaders.validateTrailer(trailer);
                }
                throw new IOException("Too many USB HTTP trailers");
            }
            for (int remaining = (int) size; remaining > 0;) {
                fill();
                int count = Math.min(end - begin, remaining);
                result.write(input, begin, count);
                begin += count;
                remaining -= count;
            }
            if (readByte() != '\r' || readByte() != '\n')
                throw new IOException("Invalid USB HTTP chunk delimiter");
        }
        throw new IOException("Too many USB HTTP chunks");
    }

    @Override public void close() {
        // Do not acquire exchange()'s monitor: UI cancellation must be able
        // to close the USB connection while a bulkTransfer is blocked.
        if (!closed.compareAndSet(false, true)) return;
        disconnect();
    }

    private void disconnect() {
        UsbDeviceConnection c;
        synchronized (lifecycle) { c = connection; connection = null; }
        if (c == null) return;
        try { c.releaseInterface(usbInterface); } catch (RuntimeException ignored) { }
        try { c.close(); } catch (RuntimeException ignored) { }
    }
}
