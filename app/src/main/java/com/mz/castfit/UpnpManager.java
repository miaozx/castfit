package com.mz.castfit;

import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;

import org.jupnp.android.AndroidUpnpService;
import org.jupnp.android.AndroidUpnpServiceImpl;
import org.jupnp.model.NetworkAddress;
import org.jupnp.model.meta.LocalDevice;

import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.util.List;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Binds jUPnP's Android service and registers the DMR for the lifetime of CastService. */
public final class UpnpManager {

    private static final String TAG = "CastFitUpnp";

    private final Context context;
    private AndroidUpnpService service;
    private LocalDevice device;
    // Serialize address probing and socket replacement away from the UI thread.
    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1);
    private ScheduledFuture<?> probe;
    private volatile DlnaSsdpResponder dlnaResponder;
    private boolean registered;
    private volatile int state = R.string.receiver_starting;
    private volatile String problem = "";

    int status() {
        DlnaSsdpResponder r = dlnaResponder;
        if (r == null) return state;
        if (!r.isRunning()) return R.string.receiver_retry;
        return r.joined ? R.string.receiver_ready : R.string.receiver_join;
    }

    String detail() {
        DlnaSsdpResponder r = dlnaResponder;
        if (r == null) return problem;
        if (r.failure != null) return r.ip() + "   " + r.failure;
        return context.getString(R.string.receiver_detail, r.ip(), r.searches, r.replies);
    }

    private String advertisedLocation;
    private final BroadcastReceiver networkChanges = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (bound && service != null && device != null) startDlnaResponder();
        }
    };
    private boolean bound;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            service = (AndroidUpnpService) binder;
            try {
                device = DmrDeviceFactory.create(context);
                service.getRegistry().addDevice(device);
                Log.i(TAG, "DMR registered: " + device.getIdentity().getUdn());
                startDlnaResponder();
            } catch (Throwable t) {
                device = null;
                state = R.string.receiver_failed;
                problem = t.getClass().getSimpleName();
                Log.e(TAG, "Could not register DMR", t);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            state = R.string.receiver_retry;
            cancelProbe();
            service = null;
            device = null;
        }
    };

    public UpnpManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public void start() {
        if (bound) return;
        context.registerReceiver(networkChanges,
                new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        registered = true;
        try {
            bound = context.bindService(
                    new Intent(context, AndroidUpnpServiceImpl.class),
                    connection,
                    Context.BIND_AUTO_CREATE);
            if (!bound) state = R.string.receiver_failed;
        } catch (Throwable t) {
            Log.e(TAG, "bindService failed", t);
            state = R.string.receiver_failed;
            problem = t.getClass().getSimpleName();
            bound = false;
        }
    }

    private void cancelProbe() {
        if (probe != null) probe.cancel(false);
        worker.execute(this::closeResponder);
    }

    private void closeResponder() {
        if (dlnaResponder != null) dlnaResponder.stop();
        dlnaResponder = null;
        advertisedLocation = null;
    }

    private void startDlnaResponder() {
        cancelProbe();
        AndroidUpnpService svc = service;
        LocalDevice dev = device;
        // Keep probing after slow boot, address changes and multicast socket failures.
        probe = worker.scheduleWithFixedDelay(() -> refresh(svc, dev), 0, 5, TimeUnit.SECONDS);
    }

    private void refresh(AndroidUpnpService svc, LocalDevice dev) {
        try {
            org.jupnp.transport.Router router = svc.get().getRouter();
            if (!router.isEnabled()) router.enable();
            List<NetworkAddress> servers = router.getActiveStreamServers(null);
            state = R.string.receiver_network;
            problem = "";
            if (servers != null) {
                for (NetworkAddress server : servers) {
                    if (!(server.getAddress() instanceof Inet4Address)
                            || server.getAddress().isLoopbackAddress()
                            || NetworkInterface.getByInetAddress(server.getAddress()) == null) continue;
                    String ip = server.getAddress().getHostAddress();
                    String location = "http://" + ip + ":" + server.getPort()
                            + "/upnp/dev/" + dev.getIdentity().getUdn().getIdentifierString() + "/desc";
                    if (location.equals(advertisedLocation) && dlnaResponder.isRunning()) return;
                    closeResponder();
                    dlnaResponder = new DlnaSsdpResponder(dev.getIdentity().getUdn().toString(), ip, location);
                    dlnaResponder.start();
                    advertisedLocation = location;
                    Log.i(TAG, "DLNA SSDP responder: " + location);
                    return;
                }
            }
        } catch (Exception | LinkageError e) {
            state = R.string.receiver_retry;
            problem = e.getClass().getSimpleName();
            Log.d(TAG, "waiting for stream server", e);
        }
        closeResponder();
    }

    public void stop() {
        if (registered) context.unregisterReceiver(networkChanges);
        cancelProbe();
        worker.shutdown();
        if (!bound) return;
        try {
            if (service != null && device != null) {
                service.getRegistry().removeDevice(device);
                Log.i(TAG, "DMR removed");
            }
        } catch (Throwable t) {
            Log.w(TAG, "removeDevice failed", t);
        }
        try {
            context.unbindService(connection);
        } catch (Throwable t) {
            Log.w(TAG, "unbindService failed", t);
        }
        bound = false;
        service = null;
        device = null;
    }
}
