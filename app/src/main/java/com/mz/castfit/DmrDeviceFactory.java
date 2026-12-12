package com.mz.castfit;

import android.content.Context;
import android.provider.Settings;

import com.mz.castfit.avt.AVTransportServiceImpl;
import com.mz.castfit.cm.ConnectionManagerServiceImpl;
import com.mz.castfit.rcs.RenderingControlServiceImpl;

import org.jupnp.binding.annotations.AnnotationLocalServiceBinder;
import org.jupnp.model.meta.DeviceDetails;
import org.jupnp.model.meta.DeviceIdentity;
import org.jupnp.model.meta.LocalDevice;
import org.jupnp.model.meta.LocalService;
import org.jupnp.model.meta.ManufacturerDetails;
import org.jupnp.model.meta.ModelDetails;
import org.jupnp.model.types.DLNADoc;
import org.jupnp.model.types.UDADeviceType;
import org.jupnp.model.types.UDN;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Builds the UPnP MediaRenderer device (DLNA DMR) from the three service implementations. */
public final class DmrDeviceFactory {

    private DmrDeviceFactory() {
    }

    public static LocalDevice create(Context context) throws Exception {
        LocalService<AVTransportServiceImpl> avt = bind(new AVTransportServiceImpl());
        LocalService<RenderingControlServiceImpl> rcs = bind(new RenderingControlServiceImpl());
        LocalService<ConnectionManagerServiceImpl> cm = bind(new ConnectionManagerServiceImpl());

        DeviceIdentity identity = new DeviceIdentity(getUdn(context));
        ManufacturerDetails manufacturer = new ManufacturerDetails("CastFit");
        ModelDetails model = new ModelDetails("CastFit DMR", "Small-screen DLNA MediaRenderer", "1.0");
        DeviceDetails details = new DeviceDetails(
                context.getString(R.string.app_name),
                manufacturer,
                model,
                new DLNADoc[]{new DLNADoc("DMR", DLNADoc.Version.V1_5)},
                null);

        //noinspection unchecked
        return new LocalDevice(
                identity,
                new UDADeviceType("MediaRenderer", 1),
                details,
                new LocalService[]{avt, rcs, cm});
    }

    @SuppressWarnings("unchecked")
    private static <T> LocalService<T> bind(T impl) throws Exception {
        Class<T> clazz = (Class<T>) impl.getClass();
        LocalService<T> service = (LocalService<T>) new AnnotationLocalServiceBinder().read(clazz);
        service.setManager(new BoundServiceManager<>(service, clazz, impl));
        return service;
    }

    /** Stable per-device UDN, so phones don't see a new renderer after every update. */
    private static UDN getUdn(Context context) {
        String androidId = Settings.Secure.getString(
                context.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null || androidId.isEmpty()) androidId = "castfit";
        UUID uuid = UUID.nameUUIDFromBytes(
                ("castfit-" + androidId).getBytes(StandardCharsets.UTF_8));
        return new UDN(uuid);
    }
}
