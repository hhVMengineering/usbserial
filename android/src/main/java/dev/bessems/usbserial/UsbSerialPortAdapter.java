package dev.bessems.usbserial;

import android.hardware.usb.UsbDeviceConnection;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;

import com.felhr.usbserial.UsbSerialDevice;
import com.felhr.usbserial.UsbSerialInterface;

import java.lang.reflect.Method;

import io.flutter.plugin.common.EventChannel;
import io.flutter.plugin.common.MethodCall;
import io.flutter.plugin.common.MethodChannel;
import io.flutter.plugin.common.MethodChannel.MethodCallHandler;
import io.flutter.plugin.common.MethodChannel.Result;
import io.flutter.plugin.common.BinaryMessenger;

public class UsbSerialPortAdapter implements MethodCallHandler, EventChannel.StreamHandler {

    private final String TAG = UsbSerialPortAdapter.class.getSimpleName();

    private int m_InterfaceId;
    private UsbDeviceConnection m_Connection;
    private UsbSerialDevice m_SerialDevice;
    private BinaryMessenger m_Messenger;
    private String m_MethodChannelName;
    private EventChannel.EventSink m_EventSink;
    private Handler m_handler;

    UsbSerialPortAdapter(BinaryMessenger messenger, int interfaceId, UsbDeviceConnection connection, UsbSerialDevice serialDevice) {
        m_Messenger = messenger;
        m_InterfaceId = interfaceId;
        m_Connection = connection;
        m_SerialDevice = serialDevice;
        m_MethodChannelName = "usb_serial/UsbSerialPortAdapter/" + String.valueOf(interfaceId);
        m_handler = new Handler(Looper.getMainLooper());
        final MethodChannel channel = new MethodChannel(m_Messenger, m_MethodChannelName);
        channel.setMethodCallHandler(this);
        final EventChannel eventChannel = new EventChannel(m_Messenger, m_MethodChannelName + "/stream");
        eventChannel.setStreamHandler(this);
    }

    String getMethodChannelName() {
        return m_MethodChannelName;
    }

    private void setPortParameters(int baudRate, int dataBits, int stopBits, int parity) {
        m_SerialDevice.setBaudRate(baudRate);
        m_SerialDevice.setDataBits(dataBits);
        m_SerialDevice.setStopBits(stopBits);
        m_SerialDevice.setParity(parity);
    }

    private void setFlowControl( int flowControl ) {
        m_SerialDevice.setFlowControl(flowControl);
    }

    /**
     * Configures the USB-UART bulk IN latency timer (ms) when supported by the
     * underlying bridge chip (e.g. FTDI default 16 ms -> 1-2 ms). Gracefully
     * returns false on non-FTDI chips without throwing.
     */
    private boolean setLatencyTimer(int latencyMs) {
        if (m_SerialDevice == null) {
            return false;
        }
        final int clampedMs = Math.max(1, Math.min(255, latencyMs));
        try {
            Method method = m_SerialDevice.getClass().getMethod("setLatencyTimer", int.class);
            method.invoke(m_SerialDevice, clampedMs);
            return true;
        } catch (NoSuchMethodException ignored) {
            // Fall through to direct FTDI SIO vendor control transfer when applicable.
        } catch (Throwable t) {
            Log.w(TAG, "Reflective setLatencyTimer failed: " + t.getMessage());
        }

        final String deviceClassName = m_SerialDevice.getClass().getSimpleName();
        if (deviceClassName.contains("FTDI") && m_Connection != null) {
            try {
                // FTDI_SIO_SET_LATENCY_TIMER_REQUEST = 0x09, USB_TYPE_VENDOR | USB_DIR_OUT = 0x40
                final int requestType = 0x40;
                final int request = 0x09;
                final int wIndex = Math.max(1, m_InterfaceId + 1);
                int rc = m_Connection.controlTransfer(
                        requestType, request, clampedMs, wIndex, null, 0, 250);
                if (rc < 0) {
                    rc = m_Connection.controlTransfer(
                            requestType, request, clampedMs, 0, null, 0, 250);
                }
                return rc >= 0;
            } catch (Throwable t) {
                Log.w(TAG, "FTDI setLatencyTimer controlTransfer failed: " + t.getMessage());
            }
        }
        return false;
    }

    private UsbSerialInterface.UsbReadCallback mCallback = new UsbSerialInterface.UsbReadCallback() {

        @Override
        public void onReceivedData(byte[] arg0)
        {
            if ( m_EventSink != null ) {
                m_handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if ( m_EventSink != null ) {
                            m_EventSink.success(arg0);
                        }
                    }
                });
            }
        }

    };

    private Boolean open() {
        if ( m_SerialDevice.open() ) {
            m_SerialDevice.read(mCallback);
            return true;
        } else {
            return false;
        }
    }

    private Boolean close() {
        m_SerialDevice.close();
        return true;
    }

    private void write( byte[] data ) {
        m_SerialDevice.write(data);
    }

    // return true if the object is to be kept, false if it is to be destroyed.
    public void onMethodCall(MethodCall call, Result result) {

        switch (call.method) {
            case "close":
                result.success(close());
                break;
            case "open":
                result.success(open());
                break;
            case "write":
                write((byte[])call.argument("data"));
                result.success(true);
                break;

            case "setPortParameters":
                setPortParameters((int) call.argument("baudRate"), (int) call.argument("dataBits"),
                        (int) call.argument("stopBits"), (int) call.argument("parity"));
                result.success(null);
                break;

            case "setFlowControl":
                setFlowControl((int) call.argument("flowControl"));
                result.success(null);
                break;

            case "setDTR": {
                boolean v = call.argument("value");
                m_SerialDevice.setDTR(v);
                if (v == true) {
                    Log.e(TAG, "set DTR to true");
                } else {
                    Log.e(TAG, "set DTR to false");
                }
                result.success(null);
                break;
            }
            case "setRTS": {
                boolean v = call.argument("value");
                m_SerialDevice.setRTS(v);
                result.success(null);
                break;
            }
            case "setLatencyTimer": {
                Integer latencyMs = call.argument("latencyMs");
                int targetMs = (latencyMs != null) ? latencyMs : 1;
                result.success(setLatencyTimer(targetMs));
                break;
            }

            default:
                result.notImplemented();
        }
    }

    @Override
    public void onListen(Object o, EventChannel.EventSink eventSink) {
        m_EventSink = eventSink;

    }

    @Override
    public void onCancel(Object o) {
        m_EventSink = null;

    }




}