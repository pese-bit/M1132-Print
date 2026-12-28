package org.m1132print;

import android.hardware.usb.UsbDevice;

class PrinterManager {
    interface Listener { void onPrinterChanged(); }
    private Listener listener;
    private final UsbDevice device = new UsbDevice();
    void addListener(Listener l) { listener = l; }
    boolean ready() { return true; }
    UsbDevice device() { return device; }
}
