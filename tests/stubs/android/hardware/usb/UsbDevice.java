package android.hardware.usb;
public final class UsbDevice {
    private final UsbInterface[] interfaces;
    public int vendor;
    public int getVendorId() { return vendor; }
    public UsbDevice(UsbInterface... interfaces) { this.interfaces = interfaces; }
    public int getInterfaceCount() { return interfaces.length; }
    public UsbInterface getInterface(int i) { return interfaces[i]; }
}
