package com.galaxyuniversalio;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Runs against classes from the assembled APK. No hardware or network involved. */
public final class AndroidScanSmoke implements EsclScanClient.Transport {
    private static final String CAPS = "<scan:ScannerCapabilities xmlns:scan='http://schemas.hp.com/imaging/escl/2011/05/03'"
            + " xmlns:pwg='http://www.pwg.org/schemas/2010/12/sm'><scan:Adf><scan:AdfSimplexInputCaps>"
            + "<scan:MaxWidth>3508</scan:MaxWidth><scan:MaxHeight>4960</scan:MaxHeight>"
            + "<scan:SettingProfiles><scan:SettingProfile><scan:ColorMode>RGB24</scan:ColorMode>"
            + "<pwg:DocumentFormat>image/jpeg</pwg:DocumentFormat>"
            + "<scan:DiscreteResolution><scan:XResolution>200</scan:XResolution><scan:YResolution>200</scan:YResolution></scan:DiscreteResolution>"
            + "</scan:SettingProfile></scan:SettingProfiles></scan:AdfSimplexInputCaps></scan:Adf></scan:ScannerCapabilities>";
    int started, delivered, deleted;

    @Override public String origin() { return "http://localhost"; }
    @Override public String jobPath(String location) throws IOException { return EsclProtocol.usbJobPath(location); }
    @Override public void close() { }

    @Override public EsclScanClient.Reply exchange(String method, String path, String type, byte[] body, int limit)
            throws IOException {
        if (path.equals("/eSCL/ScannerCapabilities"))
            return new EsclScanClient.Reply(200,null,"text/xml",CAPS.getBytes(StandardCharsets.UTF_8));
        if ("POST".equals(method)) {
            String ticket = new String(body, StandardCharsets.UTF_8);
            if (!ticket.contains("XResolution>200<") || !ticket.contains(">Feeder<") || ++started != 1)
                throw new AssertionError("Bad scan settings or duplicated job");
            return new EsclScanClient.Reply(201,"http://printer.local/eSCL/ScanJobs/a/",null,new byte[0]);
        }
        if ("DELETE".equals(method)) { deleted++; return new EsclScanClient.Reply(204,null,null,new byte[0]); }
        if (!path.equals("/eSCL/ScanJobs/a/NextDocument")) throw new AssertionError("Unexpected job URL");
        if (delivered == 2) return new EsclScanClient.Reply(404,null,null,new byte[0]);
        Bitmap b = Bitmap.createBitmap(320,452,Bitmap.Config.ARGB_8888);
        b.eraseColor(delivered++ == 0 ? Color.RED : Color.BLUE);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        if (!b.compress(Bitmap.CompressFormat.JPEG,90,jpeg)) throw new AssertionError("JPEG encoding");
        b.recycle();
        return new EsclScanClient.Reply(200,null,"image/jpeg",jpeg.toByteArray());
    }

    public static void main(String[] args) throws Exception {
        AndroidScanSmoke device = new AndroidScanSmoke();
        List<byte[]> pages = EsclScanClient.scan(device,true,true,null);
        if (pages.size()!=2 || device.deleted!=1 || device.started!=1) throw new AssertionError("Wrong job counts");
        File output = File.createTempFile("two-pages-", ".pdf",new File("/data/local/tmp"));
        try {
            try (FileOutputStream sink = new FileOutputStream(output)) { ScannedPdfWriter.write(pages,sink); }
            try (PdfRenderer pdf = new PdfRenderer(ParcelFileDescriptor.open(output,ParcelFileDescriptor.MODE_READ_ONLY))) {
                if (pdf.getPageCount()!=2) throw new AssertionError("PDF page count");
                for (int i=0; i<2; i++) try (PdfRenderer.Page page = pdf.openPage(i)) {
                    Bitmap pix = Bitmap.createBitmap(page.getWidth(),page.getHeight(),Bitmap.Config.ARGB_8888);
                    page.render(pix,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    int rgb = pix.getPixel(pix.getWidth()/2,pix.getHeight()/2);
                    pix.recycle();
                    if ((i==0 ? Color.red(rgb)-Color.blue(rgb) : Color.blue(rgb)-Color.red(rgb)) < 160)
                        throw new AssertionError("PDF content or page order");
                }
            }
            System.out.println("PASS Android 13 mock ADF 200dpi, exactly one job, rendered 2 ordered PDF pages");
        } finally { output.delete(); }
    }
}
