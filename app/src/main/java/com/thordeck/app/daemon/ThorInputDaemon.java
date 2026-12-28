package com.thordeck.app.daemon;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/**
 * Lightweight local loopback key-injection helper started via ADB shell (uid=2000) from Termux:
 *   APK=$(adb shell pm path com.thordeck.app | tr -d '\r' | sed 's/package://')
 *   adb shell "CLASSPATH=$APK nohup app_process /system/bin com.thordeck.app.daemon.ThorInputDaemon >/dev/null 2>&1 &"
 *
 * Binds strictly to 127.0.0.1:47621 and injects KeyEvents via Android's InputManager (<2ms latency)
 * so Thor Deck can remap gamepad buttons into Termux/any app without touching Gboard on Screen-2.
 */
public final class ThorInputDaemon {

    public static final int PORT = 47621;

    private static Object inputManagerInstance;
    private static Method injectMethod;
    private static Method setDisplayIdMethod;

    public static void main(String[] args) {
        try {
            initInputManager();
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
    }

    private static void handleClient(Socket client) {
        try (Socket s = client;
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
             PrintWriter out = new PrintWriter(new OutputStreamWriter(s.getOutputStream()), true)) {
            String line;
            while ((line = in.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty()) continue;

                if ("PING".equals(line)) {
                    out.println("PONG");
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
                } else {
                    out.println("ERR");
                }
            }
        } catch (Throwable ignored) {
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
}
