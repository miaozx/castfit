package com.mz.castfit.cm;

import org.jupnp.support.connectionmanager.ConnectionManagerService;
import org.jupnp.support.model.ConnectionInfo;
import org.jupnp.support.model.ProtocolInfo;
import org.jupnp.support.model.ProtocolInfos;

/**
 * DLNA ConnectionManager. Declares what we can sink (HTTP audio/video streams).
 */
public class ConnectionManagerServiceImpl extends ConnectionManagerService {

    public ConnectionManagerServiceImpl() {
        super(buildSource(), buildSink(), new ConnectionInfo());
    }

    private static ProtocolInfos buildSource() {
        return new ProtocolInfos();
    }

    private static ProtocolInfos buildSink() {
        return new ProtocolInfos(
                new ProtocolInfo("http-get:*:video/mp4:*"),
                new ProtocolInfo("http-get:*:video/x-matroska:*"),
                new ProtocolInfo("http-get:*:video/mpeg:*"),
                new ProtocolInfo("http-get:*:video/mp2t:*"),
                new ProtocolInfo("http-get:*:application/vnd.apple.mpegurl:*"),
                new ProtocolInfo("http-get:*:application/x-mpegURL:*"),
                new ProtocolInfo("http-get:*:audio/mpeg:*"),
                new ProtocolInfo("http-get:*:audio/mp4:*"),
                new ProtocolInfo("http-get:*:*:*"));
    }
}
