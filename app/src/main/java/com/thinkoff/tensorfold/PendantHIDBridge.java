package com.thinkoff.tensorfold;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

/**
 * Offline Android BLE GATT client for the LocalFrontier ESP32-S3 HID pendant.
 * Play-Store friendly: uses standard BLE GATT only (no AccessibilityService, no ADB, no root, no cloud).
 */
@SuppressLint("MissingPermission")
final class PendantHIDBridge {
    private static final PendantHIDBridge INSTANCE = new PendantHIDBridge();
    static PendantHIDBridge get() { return INSTANCE; }

    /** Not in the Google Play build: it has no Bluetooth permission. */
    static final boolean OFFERED = BuildConfig.PENDANT_REMOTE;

    interface Listener {
        void onStateChanged();
    }

    private static final String TAG = "PendantHID";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicInteger nextId = new AtomicInteger(1);
    private final ConcurrentHashMap<Integer, PendingReply> pending = new ConcurrentHashMap<>();

    private volatile String stateLabel = "Disconnected";
    private volatile String connectedName = null;
    private volatile String lastStatus = "";
    private volatile String lastError = null;
    private volatile boolean scanning = false;
    private volatile boolean connecting = false;
    private volatile boolean ready = false;   // replies are switched on: a command sent before would never be answered
    private volatile Listener listener;

    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic cmdChar;
    private BluetoothGattCharacteristic replyChar;
    private BluetoothGattCharacteristic statusChar;
    private BluetoothGattCharacteristic videoChar;
    private BluetoothGatt leaving;   // disconnect() was asked: its last commands are still on their way

    private static final class PendingReply {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<PendantHIDCore.Reply> reply = new AtomicReference<>();
    }

    private PendantHIDBridge() {}

    void setListener(Listener l) {
        restartUntil = 0;   // the user connects by hand: every state is told again
        listener = l;
    }
    boolean isConnected() { return ready && connectedName != null && gatt != null && cmdChar != null; }
    boolean isScanning() { return scanning; }
    String stateLabel() { return stateLabel; }
    String lastStatus() { return lastStatus; }
    String lastError() { return lastError; }

    private void notifyUi() {
        Listener l = listener;
        if (l != null && !quiet()) l.onStateChanged();
        if (cam.running()) main.post(this::cameraLink);
    }

    // ---- GATT operations, strictly one after another ----

    /** Android refuses (or loses) an operation that starts before the last one was answered. */
    private static final int OP_NOW = 0, OP_WRITE = 1, OP_NOTIFY = 2, OP_MTU = 3, OP_SERVICES = 4, OP_PHY = 5;

    private final class Op {
        final BluetoothGatt link;
        final int kind;
        final long limitMs;
        final BooleanSupplier start;
        final Runnable failed;   // not started, or no answer within the limit; may be null
        int id;                  // OP_WRITE: the command's number
        final Runnable tooLate = () -> tooLate(this);

        Op(BluetoothGatt link, int kind, long limitMs, BooleanSupplier start, Runnable failed) {
            this.link = link;
            this.kind = kind;
            this.limitMs = limitMs;
            this.start = start;
            this.failed = failed;
        }
    }

    private final ArrayDeque<Op> ops = new ArrayDeque<>();   // also the lock for runningOp
    private Op runningOp;

    private void queue(Op op) {
        synchronized (ops) {
            ops.add(op);
            nextOp();
        }
    }

    private void nextOp() {
        while (runningOp == null && !ops.isEmpty()) {
            Op op = ops.poll();
            boolean started;
            runningOp = op;
            try {
                started = op.start.getAsBoolean();
            } catch (RuntimeException e) {   // the permission was taken back, or Bluetooth went off
                started = false;
            }
            if (started && op.kind != OP_NOW) {
                main.postDelayed(op.tooLate, op.limitMs);
                return;
            }
            runningOp = null;
            if (!started && op.failed != null) op.failed.run();
        }
    }

    /** The answer to the running operation came: returns it and starts the next one. Null for an answer nobody waits for. */
    private Op answeredOp(BluetoothGatt link, int kind) {
        synchronized (ops) {
            Op op = runningOp;
            if (op == null || op.link != link || op.kind != kind) return null;
            main.removeCallbacks(op.tooLate);
            runningOp = null;
            nextOp();
            return op;
        }
    }

    private void tooLate(Op op) {
        synchronized (ops) {
            if (runningOp != op) return;
            Log.w(TAG, "no answer to operation " + op.kind);
            runningOp = null;
            if (op.failed != null) op.failed.run();
            nextOp();
        }
    }

    /** The link is gone: nothing more is sent on it. */
    private void forgetOps(BluetoothGatt link) {
        synchronized (ops) {
            ops.removeIf(op -> op.link == link);
            if (runningOp != null && runningOp.link == link) {
                main.removeCallbacks(runningOp.tooLate);
                runningOp = null;
            }
            nextOp();
        }
    }

    void connect(Context ctx) {
        if (connecting || scanning || isConnected()) return;
        dropped = false;
        Context app = ctx.getApplicationContext();
        lastError = null;
        BluetoothManager bm = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm != null ? bm.getAdapter() : null;
        if (adapter == null || !adapter.isEnabled()) {
            stateLabel = "Bluetooth Off";
            lastError = "Turn on Bluetooth and try again.";
            notifyUi();
            return;
        }

        // Prefer already-bonded LocalFrontier / ESP32 Agent device first.
        try {
            for (BluetoothDevice d : adapter.getBondedDevices()) {
                String n = d.getName();
                if (PendantHIDCore.isBoard(n)) {
                    connectDevice(app, d);
                    return;
                }
            }
        } catch (SecurityException se) {
            lastError = "Bluetooth permission required.";
            stateLabel = "Permission Needed";
            notifyUi();
            return;
        }

        // On Android 9-11 (API <= 30), BLE scanning requires location permission; stay location-free
        // by connecting only to the already-paired LocalFrontier device from bonded devices.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.R) {
            lastError = "Pair the board in Android's Bluetooth settings first (the entry without “CLI”), then tap Connect.";
            stateLabel = "Not paired yet";
            notifyUi();
            return;
        }

        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            lastError = "BLE scanner unavailable.";
            stateLabel = "Disconnected";
            notifyUi();
            return;
        }
        scanning = true;
        stateLabel = "Looking for the board…";
        notifyUi();

        ScanFilter filter = new ScanFilter.Builder()
                .setServiceUuid(new ParcelUuid(PendantHIDCore.SERVICE_UUID))
                .build();
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        try {
            scanner.startScan(Collections.singletonList(filter), settings, scanCallback(app));
            scanning = true;   // scanCallback() ended an older scan
            ScanCallback mine = activeScanCallback;
            main.postDelayed(() -> {
                if (!scanning || activeScanCallback != mine) return;
                stopScan();
                lastError = PendantHIDCore.NOT_FOUND;
                stateLabel = "Disconnected";
                notifyUi();
            }, 20_000);
        } catch (SecurityException se) {
            scanning = false;
            lastError = "Bluetooth scan permission required.";
            stateLabel = "Permission Needed";
            notifyUi();
        }
    }

    /** Only a board this phone is paired with, never a scan: for the app's own start. */
    void connectPaired(Context ctx) {
        BluetoothManager bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter a = bm != null ? bm.getAdapter() : null;
        if (a == null || !a.isEnabled()) return;
        try {
            for (BluetoothDevice d : a.getBondedDevices()) {
                String n = d.getName();
                if (PendantHIDCore.isBoard(n)) {
                    connect(ctx);
                    return;
                }
            }
        } catch (SecurityException ignored) {}
    }

    void disconnect() {
        stopCamera();
        restartUntil = 0;
        dropLink();
    }

    private void dropLink() {
        stopScan();
        if (endPairing != null) endPairing.run();
        BluetoothGatt g = gatt;
        if (g != null) {
            leaving = g;
            // Best-effort release so no button/key is ever left held; the link ends when it is out.
            if (isConnected()) tell("reset");
            else forgetOps(g);
            queue(new Op(g, OP_NOW, 0, () -> {
                try { g.disconnect(); } catch (Exception ignored) {}
                try { g.close(); } catch (Exception ignored) {}
                return true;
            }, null));
        }
        cleanup("Disconnected");
    }

    PendantHIDCore.Reply send(String command, long timeoutMs) {
        if (!isConnected()) {
            return new PendantHIDCore.Reply(0, false, "Pendant is not connected. Open Settings -> Pendant Remote to connect.");
        }
        int id = allocId();
        PendingReply pr = new PendingReply();
        pending.put(id, pr);
        // Only the command's first word is logged: "type" carries what the user wrote.
        String word = command.split(" ", 2)[0];
        if (!writeCmd(id, command)) {
            pending.remove(id);
            Log.w(TAG, "not sent #" + id + ": " + word);
            return new PendantHIDCore.Reply(id, false, "Failed to write command over BLE.");
        }
        Log.i(TAG, "sent #" + id + ": " + word);
        try {
            if (!pr.latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                pending.remove(id);
                Log.w(TAG, "no answer #" + id + ": " + word);
                return new PendantHIDCore.Reply(id, false, "The board did not answer. If another phone uses it, turn Bluetooth off there.");
            }
        } catch (InterruptedException ie) {
            pending.remove(id);
            Thread.currentThread().interrupt();
            return new PendantHIDCore.Reply(id, false, "Interrupted waiting for pendant reply.");
        }
        PendantHIDCore.Reply r = pr.reply.get();
        Log.i(TAG, "answer #" + id + ": " + (r == null ? "none" : r.ok ? "ok" : "error"));
        return r != null ? r : new PendantHIDCore.Reply(id, false, "Pendant disconnected.");
    }

    AgentTools.Result run(AgentTools.Call call) {
        PendantHIDCore.Command cmd = PendantHIDCore.wireCommand(call.name, call.args);
        if (!cmd.isOk()) return AgentTools.Result.refused(cmd.error);
        PendantHIDCore.Reply reply = null;
        for (String piece : PendantHIDCore.pieces(cmd.wire)) {
            reply = send(piece, 5000);
            if (!reply.ok) break;
        }
        if (reply.ok) {
            return new AgentTools.Result("Done via offline HID pendant: " + cmd.summary + ".", "🖱 " + cmd.summary, false);
        }
        return AgentTools.Result.refused("pendant returned: " + reply.detail);
    }

    String testWiggle() {
        String[] steps = {"move 60 0", "move 0 60", "move -60 0", "move 0 -60"};
        for (String step : steps) {
            PendantHIDCore.Reply r = send(step, 4000);
            if (!r.ok) return "Error: " + r.detail;
        }
        return "Cursor moved in a square (all 4 steps ok).";
    }

    private int allocId() {
        int id = nextId.getAndIncrement();
        if (id >= 999_999) nextId.set(1);
        return id;
    }

    private ScanCallback activeScanCallback;

    private ScanCallback scanCallback(Context app) {
        stopScan();
        activeScanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                BluetoothDevice dev = result != null ? result.getDevice() : null;
                if (dev == null || !scanning) return;
                String n = result.getScanRecord() != null ? result.getScanRecord().getDeviceName() : null;
                if (n == null) n = dev.getName();
                if (n != null && !PendantHIDCore.isBoard(n)) return;
                stopScan();
                if (dev.getBondState() == BluetoothDevice.BOND_BONDED) connectDevice(app, dev);
                else pair(app, dev);
            }

            @Override
            public void onScanFailed(int errorCode) {
                scanning = false;
                lastError = "BLE scan failed (" + errorCode + ").";
                stateLabel = "Disconnected";
                notifyUi();
            }
        };
        return activeScanCallback;
    }

    private void stopScan() {
        scanning = false;
        if (scanner != null && activeScanCallback != null) {
            try { scanner.stopScan(activeScanCallback); } catch (Exception ignored) {}
        }
        activeScanCallback = null;
    }

    /** The board only answers a paired phone, and pairing is also what makes it this phone's mouse and keyboard. */
    private Runnable endPairing;   // takes the pairing listener and its timers down; main thread only

    private void pair(Context app, BluetoothDevice dev) {
        connecting = true;
        Log.i(TAG, "pairing");
        stateLabel = "Pairing with the board…";
        notifyUi();
        BroadcastReceiver done = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (d == null || !d.getAddress().equals(dev.getAddress())) return;
                int state = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
                if (state == BluetoothDevice.BOND_BONDING) return;
                if (endPairing != null) endPairing.run();
                Log.i(TAG, "pairing " + (state == BluetoothDevice.BOND_BONDED ? "ok" : "failed"));
                if (state == BluetoothDevice.BOND_BONDED) {
                    // Android starts the mouse and keyboard on the same link first.
                    main.postDelayed(() -> {
                        if (connecting && gatt == null) connectDevice(app, dev);   // not after a Disconnect in between
                    }, 1500);
                } else {
                    pairFailed();
                }
            }
        };
        app.registerReceiver(done, new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED));
        // The question on the phone was left unanswered: give up after a minute, so Connect works again.
        Runnable tooLong = () -> {
            if (endPairing != null) endPairing.run();
            pairFailed();
        };
        main.postDelayed(tooLong, 60_000);
        endPairing = () -> {
            endPairing = null;
            main.removeCallbacks(tooLong);
            try { app.unregisterReceiver(done); } catch (IllegalArgumentException ignored) {}
        };
        if (!dev.createBond()) {
            endPairing.run();
            pairFailed();
        }
    }

    private void pairFailed() {
        lastError = "Pairing did not work. Unplug the board, plug it in again and tap Connect within 3 minutes.";
        cleanup("Not paired yet");
    }

    private void connectDevice(Context app, BluetoothDevice dev) {
        String name = dev.getName();
        if (name == null || name.isEmpty()) name = "LocalFrontier";
        connecting = true;
        ready = false;
        stateLabel = "Connecting to " + name + "…";
        notifyUi();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            gatt = dev.connectGatt(app, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        } else {
            gatt = dev.connectGatt(app, false, gattCallback);
        }
        if (gatt == null) {
            lastError = "Bluetooth could not start the connection. Turn Bluetooth off and on.";
            cleanup("Disconnected");
        }
    }

    /** False without a link. Not accepted by Android or by the board: the waiting send() gets the reason. */
    private boolean writeCmd(int id, String command) {
        BluetoothGatt g = gatt;
        BluetoothGattCharacteristic c = cmdChar;
        if (g == null || c == null) return false;
        byte[] bytes = PendantHIDCore.encodeRequest(id, command).getBytes(StandardCharsets.UTF_8);
        int writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT;   // the board confirms it (onCharacteristicWrite)
        Op op = new Op(g, OP_WRITE, 5000, () -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return g.writeCharacteristic(c, bytes, writeType) == 0;
            }
            c.setWriteType(writeType);
            c.setValue(bytes);
            return g.writeCharacteristic(c);
        }, () -> refused(id, "Failed to write command over BLE."));
        op.id = id;
        queue(op);
        return true;
    }

    /** A command whose answer nobody waits for. */
    private void tell(String command) {
        writeCmd(allocId(), command);
    }

    private void refused(int id, String why) {
        PendingReply pr = pending.remove(id);
        if (pr == null) return;
        pr.reply.set(new PendantHIDCore.Reply(id, false, why));
        pr.latch.countDown();
    }

    private void setNotify(BluetoothGatt g, BluetoothGattCharacteristic c, boolean on, Runnable failed) {
        if (g == null || c == null) return;
        queue(new Op(g, OP_NOTIFY, 10_000, () -> {
            g.setCharacteristicNotification(c, on);
            BluetoothGattDescriptor d = c.getDescriptor(PendantHIDCore.CCCD_UUID);
            if (d == null) return false;
            byte[] value = on ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE : BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return g.writeDescriptor(d, value) == 0;
            d.setValue(value);
            return g.writeDescriptor(d);
        }, failed));
    }

    /** Longer packets: the default one holds 20 bytes, which would cut long "type" lines and the board's status. */
    private void askPacketSize(BluetoothGatt g) {
        // Right after pairing the answer may never come, since the keyboard shares the link (a reviewer).
        queue(new Op(g, OP_MTU, 2500, () -> g.requestMtu(517), null));
    }

    // ---- The pendant's camera (PENDANT-CAMERA.md): live pictures on the same link, only while its view is open ----

    interface CameraListener {
        /** On the main thread: the line, or live or not, changed. */
        void onCameraState();
        /** On a Bluetooth thread: a whole JPEG. */
        void onPicture(byte[] jpeg);
    }

    private static final long BACK_TO_NORMAL_MS = 100_000;   // 60 s without the app, then the board's restart and the link

    private final PendantCameraCore.Session cam = new PendantCameraCore.Session();
    private final ExecutorService camWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "pendant-cam");
        t.setDaemon(true);
        return t;
    });
    private volatile PendantCameraCore.Assembler pictures;   // only while live
    private volatile CameraListener camListener;
    private volatile Context camApp;
    private volatile long restartUntil;   // the board leaves its camera mode with a restart: that is no error
    private volatile boolean dropped;     // the last attempt ended with a lost link, not with "Bluetooth is off"
    private volatile int packet = 23;
    private volatile int camRun;
    private boolean camLinked, camTrying;
    private boolean camConnects;          // the attempt to connect was started for the camera, not for the usual remote
    private long camAlive;

    boolean cameraRunning() { return cam.running(); }
    boolean cameraLive() { return cam.step() == PendantCameraCore.Step.LIVE; }
    String cameraLine() { return cam.line(); }
    /** Android's own pairing question is on the screen: that is not the user leaving the camera. */
    boolean isPairing() { return endPairing != null; }

    private static long now() { return SystemClock.elapsedRealtime(); }

    /** The board's restarts are part of the camera: no toast and no error window for them. */
    private boolean quiet() { return cam.running() || now() < restartUntil; }

    /** Main thread, like everything of the camera but {@link #consumeVideo}. */
    void startCamera(Context ctx, CameraListener l) {
        if (cam.running()) return;
        camApp = ctx.getApplicationContext();
        camListener = l;
        camRun++;
        camLinked = isConnected();
        camTrying = camConnects = false;
        main.postDelayed(camTick, 500);
        cameraDo(cam.start(camLinked, now()));
    }

    void stopCamera() {
        boolean looking = cam.step() == PendantCameraCore.Step.LOOKING;
        PendantCameraCore.Do next = cam.end(null);
        if (looking) endLooking();
        if (next != PendantCameraCore.Do.NOTHING) cameraDo(next);
    }

    /** The view is closed: nothing of it, nor its last line, is kept for the next one. */
    void cameraClosed(CameraListener l) {
        if (camListener != l) return;
        camListener = null;
        cam.forget();
    }

    /** The camera's own attempt to connect ends with it. The usual remote's goes on, also after the board's restart. */
    private void endLooking() {
        if (isPairing()) return;
        if (camConnects && (scanning || now() >= restartUntil)) dropLink();
        connectAfterRestart();
    }

    private final Runnable camTick = new Runnable() {
        @Override
        public void run() {
            if (!cam.running()) return;
            long now = now();
            if (isPairing()) cam.waitMore(now);
            boolean looking = cam.step() == PendantCameraCore.Step.LOOKING;
            PendantCameraCore.Do next = cam.tick(now);
            if (looking && next == PendantCameraCore.Do.END) endLooking();
            if (cameraLive() && now - camAlive >= PendantCameraCore.KEEP_ALIVE_MS - 100) {
                camAlive = now;
                tell("cam ka");
            }
            main.postDelayed(this, 500);
            if (next != PendantCameraCore.Do.NOTHING) cameraDo(next);
        }
    };

    /** After every change of the link. */
    private void cameraLink() {
        if (!cam.running()) return;
        boolean on = isConnected();
        if (on != camLinked) {
            camLinked = on;
            camTrying = false;
            cameraDo(on ? cam.linked(now()) : cam.lost(now()));
        } else if (!on && camTrying && !connecting && !scanning) {
            camTrying = false;
            cameraDo(dropped ? cam.lost(now()) : cam.end(lastError));   // Bluetooth off, not paired: trying again is no use
        }
    }

    private void cameraDo(PendantCameraCore.Do what) {
        int run = camRun;
        switch (what) {
            case CONNECT:
                // The first attempt at once; after a lost link Android needs a moment.
                main.postDelayed(() -> {
                    if (run != camRun || isConnected()) return;
                    camTrying = true;
                    if (!connecting && !scanning) camConnects = true;
                    connect(camApp);
                    cameraLink();
                }, dropped ? 1000 : 0);
                break;
            case CAM_ON:
                camWorker.execute(() -> {
                    if (run != camRun) return;
                    PendantHIDCore.Reply r = send("cam on", 5000);
                    main.post(() -> cameraAnswer(run, r));
                });
                break;
            case WATCH: watch(); break;
            case END: endCamera(); break;
            default: break;   // the line may have changed
        }
        CameraListener l = camListener;
        if (l != null) l.onCameraState();
    }

    private void cameraAnswer(int run, PendantHIDCore.Reply r) {
        if (run != camRun) {
            if (!cam.running() && r.fromBoard && r.ok) tell("cam off");   // stopped before the answer came
        } else if (r.fromBoard) {
            cameraDo(cam.answered(r.ok, r.detail, now()));
        } else {
            main.postDelayed(() -> {
                if (run == camRun) cameraDo(cam.noAnswer());
            }, 500);
        }
    }

    private void watch() {
        BluetoothGatt g = gatt;
        BluetoothGattCharacteristic c = videoChar;
        if (g == null || c == null) {
            cameraDo(cam.end(PendantCameraCore.NEW_SOFTWARE));
            return;
        }
        camAlive = now();
        pictures = new PendantCameraCore.Assembler();
        if (packet <= 23) askPacketSize(g);   // not answered while connecting
        queue(new Op(g, OP_NOW, 0, () -> g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH), null));
        setNotify(g, c, true, null);          // refused: no picture comes, and the session says so
        askPhy(g, BluetoothDevice.PHY_LE_2M_MASK);
    }

    private void askPhy(BluetoothGatt g, int phys) {
        if (adapter == null || !adapter.isLe2MPhySupported()) return;
        queue(new Op(g, OP_PHY, 1500, () -> {
            g.setPreferredPhy(phys, phys, BluetoothDevice.PHY_OPTION_NO_PREFERRED);
            return true;
        }, null));
    }

    private void endCamera() {
        camRun++;
        main.removeCallbacks(camTick);
        PendantCameraCore.Assembler a = pictures;
        pictures = null;
        BluetoothGatt g = gatt;
        if (isConnected() && cam.mayRestart()) tell("cam off");
        if (a != null) {
            Log.i(TAG, "camera: " + a.pictures() + " pictures, " + a.dropped() + " dropped, " + a.gaps() + " gaps");
            if (g != null && isConnected()) {
                setNotify(g, videoChar, false, null);
                queue(new Op(g, OP_NOW, 0, () -> g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED), null));
                askPhy(g, BluetoothDevice.PHY_LE_1M_MASK | BluetoothDevice.PHY_LE_2M_MASK);   // no wish any more
            }
        }
        if (cam.mayRestart()) {
            restartUntil = now() + BACK_TO_NORMAL_MS;
            if (!isConnected()) connectAfterRestart();
        }
    }

    /** The board went back to its normal mode after the camera: the phone connects to it again by itself. */
    private void connectAfterRestart() {
        if (cam.running() || camApp == null || now() >= restartUntil) return;
        main.removeCallbacks(backAgain);
        main.postDelayed(backAgain, 1500);
    }

    private final Runnable backAgain = () -> {
        if (!cam.running() && now() < restartUntil) connectPaired(camApp);
    };

    private void consumeVideo(byte[] value) {
        PendantCameraCore.Assembler a = pictures;
        if (a == null) return;
        byte[] jpeg = a.add(value);
        if (jpeg == null) return;
        cam.picture(now());
        CameraListener l = camListener;
        if (l != null) l.onPicture(jpeg);
    }

    private void cleanup(String label) {
        connecting = false;
        ready = false;
        gatt = null;
        cmdChar = null;
        replyChar = null;
        statusChar = null;
        videoChar = null;
        connectedName = null;
        stateLabel = label;
        for (PendingReply pr : pending.values()) pr.latch.countDown();
        pending.clear();
        notifyUi();
    }

    private void consumeReply(byte[] value) {
        if (value == null || value.length == 0) return;
        // One packet is one whole line without a line end. The board also sends its own log lines ("blog …") here,
        // the first right after connecting: they are not answers and must never be joined to the next one.
        for (PendantHIDCore.Reply r : PendantHIDCore.replies(new String(value, StandardCharsets.UTF_8))) {
            PendingReply pr = pending.remove(r.id);
            if (pr == null) continue;
            pr.reply.set(r);
            pr.latch.countDown();
        }
    }

    private void consumeStatus(byte[] value) {
        if (value == null || value.length == 0) return;
        try {
            JSONObject obj = new JSONObject(new String(value, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            if (obj.has("up")) sb.append("up ").append(obj.optLong("up") / 1000).append("s");
            if (obj.has("heap")) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(obj.optLong("heap") / 1024).append(" KB free");
            }
            JSONObject ble = obj.optJSONObject("ble");
            if (ble != null && ble.has("mtu")) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("MTU ").append(ble.optInt("mtu"));
            }
            if (sb.length() > 0) {
                lastStatus = sb.toString();
                notifyUi();
            }
        } catch (Exception ignored) {}
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            Log.i(TAG, "link status=" + status + " state=" + newState);
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                // The services are looked up when the packet size is answered, or was not answered in time.
                packet = 23;
                askPacketSize(g);
                queue(new Op(g, OP_SERVICES, 30_000, g::discoverServices, g::disconnect));
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                forgetOps(g);
                try { g.close(); } catch (Exception ignored) {}
                if (g == leaving || gatt != null && g != gatt) return;   // an older link's end must not close the new one
                dropped = true;
                if (status != BluetoothGatt.GATT_SUCCESS && lastError == null && !quiet()) {
                    lastError = "No connection to the board (" + status + "). Is it plugged in? If it still fails, remove “ESP32 Agent” in Bluetooth settings and connect again.";
                }
                cleanup("Disconnected");
                connectAfterRestart();
            }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int mtu, int status) {
            Log.i(TAG, "packet size " + mtu + " status=" + status);
            if (status == BluetoothGatt.GATT_SUCCESS) packet = mtu;
            answeredOp(g, OP_MTU);   // the RedMagic reports the packet size twice: the second one starts nothing
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            Log.i(TAG, "services status=" + status);
            answeredOp(g, OP_SERVICES);
            if (status != BluetoothGatt.GATT_SUCCESS) {
                lastError = "Service discovery failed (" + status + ").";
                g.disconnect();
                return;
            }
            BluetoothGattService svc = g.getService(PendantHIDCore.SERVICE_UUID);
            if (svc == null) {
                lastError = "This device has no LocalFrontier remote service.";
                g.disconnect();
                return;
            }
            cmdChar = svc.getCharacteristic(PendantHIDCore.CMD_UUID);
            replyChar = svc.getCharacteristic(PendantHIDCore.REPLY_UUID);
            statusChar = svc.getCharacteristic(PendantHIDCore.STATUS_UUID);
            videoChar = svc.getCharacteristic(PendantHIDCore.VIDEO_UUID);
            if (cmdChar != null && replyChar != null) {
                setNotify(g, replyChar, true, () -> {
                    if (ready) return;
                    lastError = "The board did not accept the connection. Pair it again in Bluetooth settings.";
                    g.disconnect();
                });
                setNotify(g, statusChar, true, null);
                String name = g.getDevice() != null ? g.getDevice().getName() : null;
                connectedName = (name != null && !name.isEmpty()) ? name : "LocalFrontier";
            } else {
                lastError = "The board's remote service is incomplete.";
                g.disconnect();
            }
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
            Op op = answeredOp(g, OP_WRITE);
            if (status == BluetoothGatt.GATT_SUCCESS) return;
            Log.w(TAG, "write refused, status=" + status);
            if (op != null) refused(op.id, "The board refused the command (" + status + "). Pair it again.");
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
            Log.i(TAG, "notifications status=" + status);
            answeredOp(g, OP_NOTIFY);
            if (!ready && descriptor.getCharacteristic() == replyChar) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    lastError = "The board did not accept the connection (" + status + "). Pair it again in Bluetooth settings.";
                    g.disconnect();
                    return;
                }
                ready = true;
                connecting = false;
                lastError = null;
                stateLabel = "Connected: " + connectedName;
                notifyUi();
            }
        }

        @Override
        public void onPhyUpdate(BluetoothGatt g, int txPhy, int rxPhy, int status) {
            Log.i(TAG, "phy " + txPhy + "/" + rxPhy + " status=" + status);
            answeredOp(g, OP_PHY);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
            if (PendantHIDCore.REPLY_UUID.equals(c.getUuid())) consumeReply(value);
            else if (PendantHIDCore.STATUS_UUID.equals(c.getUuid())) consumeStatus(value);
            else if (PendantHIDCore.VIDEO_UUID.equals(c.getUuid())) consumeVideo(value);
        }

        @SuppressWarnings("deprecation")
        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                byte[] v = c.getValue();
                if (PendantHIDCore.REPLY_UUID.equals(c.getUuid())) consumeReply(v);
                else if (PendantHIDCore.STATUS_UUID.equals(c.getUuid())) consumeStatus(v);
                else if (PendantHIDCore.VIDEO_UUID.equals(c.getUuid())) consumeVideo(v);
            }
        }
    };
}
