package com.thordeck.app.daemon;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lightweight local loopback key-injection & analog-stick watcher started via ADB shell (uid=2000):
 *   thor-pad-daemon
 *
 * 1. Binds strictly to 127.0.0.1:47621 and injects KeyEvents via Android's InputManager (<2ms).
 * 2. Passively reads the AYN Thor "Odin Controller" evdev node (/dev/input/event*) using shell's
 *    input group membership (no EVIOCGRAB so games keep native analog sticks) and pushes
 *    cardinal stick tilt events (LS_UP/DOWN/LEFT/RIGHT, RS_UP/DOWN/LEFT/RIGHT) to Thor Deck.
 */
public final class ThorInputDaemon {

    public static final int PORT = 47621;

    private static final int EV_ABS = 3;
    private static final int ABS_X = 0;   // Left Stick X (-32767..32767)
    private static final int ABS_Y = 1;   // Left Stick Y (-32767..32767)
    private static final int ABS_Z = 2;   // Right Stick X (-32767..32767)
    private static final int ABS_RZ = 5;  // Right Stick Y (-32767..32767)

    private static final int STICK_PRESS_THRESHOLD = 18000;
    private static final int STICK_RELEASE_THRESHOLD = 11000;

    private static Object inputManagerInstance;
    private static Method injectMethod;
    private static Method setDisplayIdMethod;
    private static Method setMotionDisplayIdMethod;

    private static final CopyOnWriteArrayList<PrintWriter> stickSubscribers =
            new CopyOnWriteArrayList<>();

    public static void main(String[] args) {
        try {
            initInputManager();
            startStickWatcher();

            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            ServerSocket serverSocket = new ServerSocket(PORT, 8, loopback);
            serverSocket.setReuseAddress(true);
            System.out.println("ThorInputDaemon listening on 127.0.0.1:" + PORT);

            while (true) {
                final Socket client = serverSocket.accept();
                client.setTcpNoDelay(true);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        handleClient(client);
                    }
                }, "ThorInputClient").start();
            }
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }

    private static void initInputManager() throws Exception {
        Class<?> imClass = Class.forName("android.hardware.input.InputManager");
        Method getInstance = imClass.getMethod("getInstance");
        inputManagerInstance = getInstance.invoke(null);
        injectMethod = imClass.getMethod("injectInputEvent", InputEvent.class, int.class);
        try {
            setDisplayIdMethod = KeyEvent.class.getMethod("setDisplayId", int.class);
        } catch (Throwable ignored) {
            setDisplayIdMethod = null;
        }
        try {
            setMotionDisplayIdMethod = MotionEvent.class.getMethod("setDisplayId", int.class);
        } catch (Throwable ignored) {
            setMotionDisplayIdMethod = null;
        }
    }

    private static void startStickWatcher() {
        Thread watcher = new Thread(new Runnable() {
            @Override
            public void run() {
                while (true) {
                    File deviceFile = findGamepadEventDevice();
                    if (deviceFile == null) {
                        sleepQuiet(2000);
                        continue;
                    }
                    readEvdevLoop(deviceFile);
                    sleepQuiet(1500);
                }
            }
        }, "ThorStickWatcher");
        watcher.setDaemon(true);
        watcher.start();
    }

    private static File findGamepadEventDevice() {
        File inputClassDir = new File("/sys/class/input");
        File[] entries = inputClassDir.listFiles();
        if (entries == null) return null;

        File fallback = null;
        for (File entry : entries) {
            String name = entry.getName();
            if (!name.startsWith("event")) continue;
            File nameFile = new File(entry, "device/name");
            String devName = readFirstLine(nameFile);
            if (devName == null) continue;
            String lower = devName.toLowerCase();
            File devNode = new File("/dev/input/" + name);
            if (!devNode.canRead()) continue;
            if (lower.contains("odin controller") || lower.contains("ayn")) {
                return devNode;
            }
            if (fallback == null && (lower.contains("controller") || lower.contains("gamepad"))) {
                fallback = devNode;
            }
        }
        return fallback;
    }

    private static String readFirstLine(File file) {
        try (BufferedReader br = new BufferedReader(new FileReader(file))) {
            return br.readLine();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void readEvdevLoop(File deviceFile) {
        // On 64-bit ARM64 Android, Linux struct input_event is 24 bytes:
        // [0..7] tv_sec, [8..15] tv_usec, [16..17] type (u16), [18..19] code (u16), [20..23] value (s32)
        byte[] buf = new byte[24];
        ByteBuffer bb = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN);

        boolean lsLeft = false, lsRight = false, lsUp = false, lsDown = false;
        boolean rsLeft = false, rsRight = false, rsUp = false, rsDown = false;

        try (FileInputStream fis = new FileInputStream(deviceFile)) {
            while (true) {
                int read = 0;
                while (read < 24) {
                    int n = fis.read(buf, read, 24 - read);
                    if (n < 0) return;
                    read += n;
                }
                int type = bb.getShort(16) & 0xFFFF;
                if (type != EV_ABS) continue;

                int code = bb.getShort(18) & 0xFFFF;
                int value = bb.getInt(20);

                if (code == ABS_X) {
                    boolean nextLeft = updateNegative(lsLeft, value);
                    boolean nextRight = updatePositive(lsRight, value);
                    if (nextLeft != lsLeft) { lsLeft = nextLeft; broadcastStick("LS_LEFT", lsLeft); }
                    if (nextRight != lsRight) { lsRight = nextRight; broadcastStick("LS_RIGHT", lsRight); }
                } else if (code == ABS_Y) {
                    boolean nextUp = updateNegative(lsUp, value);
                    boolean nextDown = updatePositive(lsDown, value);
                    if (nextUp != lsUp) { lsUp = nextUp; broadcastStick("LS_UP", lsUp); }
                    if (nextDown != lsDown) { lsDown = nextDown; broadcastStick("LS_DOWN", lsDown); }
                } else if (code == ABS_Z) {
                    boolean nextLeft = updateNegative(rsLeft, value);
                    boolean nextRight = updatePositive(rsRight, value);
                    if (nextLeft != rsLeft) { rsLeft = nextLeft; broadcastStick("RS_LEFT", rsLeft); }
                    if (nextRight != rsRight) { rsRight = nextRight; broadcastStick("RS_RIGHT", rsRight); }
                } else if (code == ABS_RZ) {
                    boolean nextUp = updateNegative(rsUp, value);
                    boolean nextDown = updatePositive(rsDown, value);
                    if (nextUp != rsUp) { rsUp = nextUp; broadcastStick("RS_UP", rsUp); }
                    if (nextDown != rsDown) { rsDown = nextDown; broadcastStick("RS_DOWN", rsDown); }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean updateNegative(boolean current, int value) {
        return current ? (value <= -STICK_RELEASE_THRESHOLD) : (value <= -STICK_PRESS_THRESHOLD);
    }

    private static boolean updatePositive(boolean current, int value) {
        return current ? (value >= STICK_RELEASE_THRESHOLD) : (value >= STICK_PRESS_THRESHOLD);
    }

    private static void broadcastStick(String buttonName, boolean down) {
        if (stickSubscribers.isEmpty()) return;
        String msg = "STICK " + buttonName + " " + (down ? "1" : "0");
        for (PrintWriter out : stickSubscribers) {
            try {
                out.println(msg);
                if (out.checkError()) {
                    stickSubscribers.remove(out);
                }
            } catch (Throwable ignored) {
                stickSubscribers.remove(out);
            }
        }
    }

    private static void handleClient(Socket client) {
        PrintWriter subscriberWriter = null;
        try (Socket s = client;
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream()), true)) {
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if ("PING".equals(line)) {
                    out.println("PONG");
                } else if ("SUBSCRIBE_STICKS".equals(line)) {
                    subscriberWriter = out;
                    stickSubscribers.add(out);
                    out.println("SUBSCRIBED");
                } else if ("QUIT".equals(line)) {
                    out.println("BYE");
                    System.exit(0);
                } else if (line.startsWith("KEY ")) {
                    String[] parts = line.split(" ");
                    if (parts.length >= 6) {
                        int action = Integer.parseInt(parts[1]);
                        int keyCode = Integer.parseInt(parts[2]);
                        int metaState = Integer.parseInt(parts[3]);
                        int repeat = Integer.parseInt(parts[4]);
                        int displayId = Integer.parseInt(parts[5]);
                        boolean ok = injectKey(action, keyCode, metaState, repeat, displayId);
                        out.println(ok ? "OK" : "ERR");
                    } else {
                        out.println("ERR");
                    }
                } else if (line.startsWith("SCROLL2 ")) {
                    String[] parts = line.split(" ");
                    if (parts.length >= 6) {
                        float vScroll = Float.parseFloat(parts[1]);
                        float hScroll = Float.parseFloat(parts[2]);
                        float x = Float.parseFloat(parts[3]);
                        float y = Float.parseFloat(parts[4]);
                        int displayId = Integer.parseInt(parts[5]);
                        boolean ok = injectScroll(vScroll, hScroll, x, y, displayId);
                        out.println(ok ? "OK" : "ERR");
                    } else {
                        out.println("ERR");
                    }
                } else if (line.startsWith("SCROLL ")) {
                    String[] parts = line.split(" ");
                    if (parts.length >= 5) {
                        float vScroll = Float.parseFloat(parts[1]);
                        float x = Float.parseFloat(parts[2]);
                        float y = Float.parseFloat(parts[3]);
                        int displayId = Integer.parseInt(parts[4]);
                        boolean ok = injectScroll(vScroll, 0f, x, y, displayId);
                        out.println(ok ? "OK" : "ERR");
                    } else {
                        out.println("ERR");
                    }
                } else {
                    out.println("ERR");
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (subscriberWriter != null) {
                stickSubscribers.remove(subscriberWriter);
            }
        }
    }

    private static boolean injectKey(int action, int keyCode, int metaState, int repeat, int displayId) {
        try {
            long now = SystemClock.uptimeMillis();
            KeyEvent event = new KeyEvent(
                    now,
                    now,
                    action,
                    keyCode,
                    repeat,
                    metaState,
                    KeyCharacterMap.VIRTUAL_KEYBOARD,
                    0,
                    KeyEvent.FLAG_FROM_SYSTEM,
                    InputDevice.SOURCE_KEYBOARD
            );
            if (setDisplayIdMethod != null && displayId >= 0) {
                try {
                    setDisplayIdMethod.invoke(event, displayId);
                } catch (Throwable ignored) {
                }
            }
            Object result = injectMethod.invoke(inputManagerInstance, event, 0);
            return !(result instanceof Boolean) || (Boolean) result;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean injectScroll(float vScroll, float hScroll, float x, float y, int displayId) {
        MotionEvent event = null;
        try {
            long now = SystemClock.uptimeMillis();
            MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[1];
            props[0] = new MotionEvent.PointerProperties();
            props[0].id = 0;
            props[0].toolType = MotionEvent.TOOL_TYPE_MOUSE;

            MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[1];
            coords[0] = new MotionEvent.PointerCoords();
            coords[0].x = x;
            coords[0].y = y;
            coords[0].setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll);
            coords[0].setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll);

            event = MotionEvent.obtain(
                    now,
                    now,
                    MotionEvent.ACTION_SCROLL,
                    1,
                    props,
                    coords,
                    0,
                    0,
                    1.0f,
                    1.0f,
                    0,
                    0,
                    InputDevice.SOURCE_MOUSE,
                    0
            );
            if (setMotionDisplayIdMethod != null && displayId >= 0) {
                try {
                    setMotionDisplayIdMethod.invoke(event, displayId);
                } catch (Throwable ignored) {
                }
            }
            Object result = injectMethod.invoke(inputManagerInstance, event, 0);
            return !(result instanceof Boolean) || (Boolean) result;
        } catch (Throwable t) {
            return false;
        } finally {
            if (event != null) {
                event.recycle();
            }
        }
    }

    private static void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
