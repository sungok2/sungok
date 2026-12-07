package com.galaxyuniversalio;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/** Direct embedding for ordinary baseline grayscale and YCbCr JFIF scanner output. */
final class JpegPdf {
    private JpegPdf() {}

    private static int word(byte[] data, int pos) {
        return (data[pos] & 255) * 256 + (data[pos + 1] & 255);
    }

    private static int[] dimensions(byte[] data) {
        if (data == null || data.length < 20 || word(data, 0) != 0xffd8
                || word(data, data.length - 2) != 0xffd9) return null;
        int[] frame = null;
        boolean jfif = false;
        for (int p = 2; p + 4 <= data.length;) {
            if ((data[p++] & 255) != 255) return null;
            int marker = data[p++] & 255;
            int size = word(data, p);
            if (size < 2 || size > data.length - p) return null;
            if (marker == 0xe0) {
                if (size < 16 || data[p+2]!='J' || data[p+3]!='F' || data[p+4]!='I'
                        || data[p+5]!='F' || data[p+6]!=0) return null;
                jfif = true;
            } else if (marker == 0xc0) {
                if (frame != null || size < 11 || data[p+2] != 8) return null;
                int components = data[p+7] & 255;
                int height = word(data, p+3), width = word(data, p+5);
                if ((components != 1 && components != 3) || size != 8 + 3*components
                        || height == 0 || width == 0 || (long)height*width > 50_000_000) return null;
                frame = new int[]{width, height, components};
            } else if (marker == 0xda) {
                return jfif && frame != null && size == 6 + 2*frame[2]
                        && (data[p+2] & 255) == frame[2] && p+size < data.length-2 ? frame : null;
            } else if (marker != 0xc4 && marker != 0xdb && marker != 0xdd && marker != 0xfe) {
                return null; // Use the platform decoder for profiles, EXIF and other JPEG variants.
            }
            p += size;
        }
        return null;
    }

    static boolean writeIfSupported(List<byte[]> pages, OutputStream sink) throws IOException {
        int[][] frames = new int[pages.size()][];
        for (int i=0; i<frames.length; i++) {
            frames[i] = dimensions(pages.get(i));
            if (frames[i] == null) return false;
        }
        DataOutputStream out = new DataOutputStream(sink);
        int[] offsets = new int[3 + 3*pages.size()];
        out.writeBytes("%PDF-1.4\n%");
        out.writeInt(0xeeeeeeee);
        out.writeByte(10);
        object(out, offsets, 1);
        out.writeBytes("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        object(out, offsets, 2);
        out.writeBytes("<< /Type /Pages /Count " + pages.size() + " /Kids [");
        for (int i=0; i<frames.length; i++) out.writeBytes((3 + i*3) + " 0 R ");
        out.writeBytes("] >>\nendobj\n");
        for (int i=0; i<frames.length; i++) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("PDF export interrupted");
            int page = 3 + i*3;
            int w = frames[i][0], h = frames[i][1];
            double scale = Math.min(555.0/w, 802.0/h);
            object(out, offsets, page);
            out.writeBytes("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /XObject << /Im "
                    + (page+1) + " 0 R >> >> /Contents " + (page+2) + " 0 R >>\nendobj\n");
            object(out, offsets, page+1);
            byte[] jpeg = pages.get(i);
            out.writeBytes("<< /Type /XObject /Subtype /Image /Width " + w + " /Height " + h
                    + " /ColorSpace /" + (frames[i][2]==1 ? "DeviceGray" : "DeviceRGB")
                    + " /BitsPerComponent 8 /Filter /DCTDecode /Length " + jpeg.length + " >>\nstream\n");
            out.write(jpeg);
            out.writeBytes("\nendstream\nendobj\n");
            object(out, offsets, page+2);
            byte[] draw = String.format(Locale.ROOT, "q %.4f 0 0 %.4f %.4f %.4f cm /Im Do Q\n",
                    w*scale, h*scale, (595-w*scale)/2, (842-h*scale)/2).getBytes(StandardCharsets.US_ASCII);
            out.writeBytes("<< /Length " + draw.length + " >>\nstream\n");
            out.write(draw);
            out.writeBytes("endstream\nendobj\n");
        }
        int xref = out.size();
        out.writeBytes("xref\n0 " + offsets.length + "\n0000000000 65535 f \n");
        for (int i=1; i<offsets.length; i++)
            out.writeBytes(String.format(Locale.ROOT,"%010d 00000 n \n",offsets[i]));
        out.writeBytes("trailer\n<< /Size " + offsets.length + " /Root 1 0 R >>\nstartxref\n"
                + xref + "\n%%EOF\n");
        out.flush();
        return true;
    }

    private static void object(DataOutputStream out, int[] offsets, int number) throws IOException {
        offsets[number] = out.size();
        out.writeBytes(number + " 0 obj\n");
    }
}
