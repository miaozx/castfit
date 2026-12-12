package com.mz.castfit.avt;

import com.mz.castfit.PlayerController;

import org.jupnp.model.ModelUtil;
import org.jupnp.model.types.UnsignedIntegerFourBytes;
import org.jupnp.support.avtransport.AbstractAVTransportService;
import org.jupnp.support.avtransport.AVTransportErrorCode;
import org.jupnp.support.avtransport.AVTransportException;
import org.jupnp.support.model.DeviceCapabilities;
import org.jupnp.support.model.MediaInfo;
import org.jupnp.support.model.PlayMode;
import org.jupnp.support.model.PositionInfo;
import org.jupnp.support.model.RecordMediumWriteStatus;
import org.jupnp.support.model.StorageMedium;
import org.jupnp.support.model.TransportAction;
import org.jupnp.support.model.TransportInfo;
import org.jupnp.support.model.TransportSettings;
import org.jupnp.support.model.TransportStatus;

/**
 * DLNA AVTransport service: receives the video URL pushed by the phone app and
 * forwards play/pause/seek to PlayerController.
 */
public class AVTransportServiceImpl extends AbstractAVTransportService {

    private final PlayerController player = PlayerController.get();

    @Override
    public void setAVTransportURI(UnsignedIntegerFourBytes instanceId, String currentURI,
                                  String currentURIMetaData) {
        player.setMediaUri(currentURI, currentURIMetaData);
    }

    @Override
    public void setNextAVTransportURI(UnsignedIntegerFourBytes instanceId, String nextURI,
                                      String nextURIMetaData) {
        player.setNextUri(nextURI, nextURIMetaData);
    }

    @Override
    public MediaInfo getMediaInfo(UnsignedIntegerFourBytes instanceId) {
        return new MediaInfo(
                safe(player.getCurrentUri()),
                safe(player.getCurrentMeta()),
                safe(player.getNextUri()),
                safe(player.getNextMeta()),
                new UnsignedIntegerFourBytes(1),
                player.getDurationTime(),
                StorageMedium.NETWORK,
                StorageMedium.NOT_IMPLEMENTED,
                RecordMediumWriteStatus.NOT_IMPLEMENTED);
    }

    @Override
    public TransportInfo getTransportInfo(UnsignedIntegerFourBytes instanceId) {
        return new TransportInfo(player.getTransportState(), TransportStatus.OK);
    }

    @Override
    public PositionInfo getPositionInfo(UnsignedIntegerFourBytes instanceId) {
        return new PositionInfo(
                0,
                player.getDurationTime(),
                safe(player.getCurrentMeta()),
                safe(player.getCurrentUri()),
                player.getPositionTime(),
                player.getPositionTime(),
                Integer.MAX_VALUE,
                Integer.MAX_VALUE);
    }

    @Override
    public DeviceCapabilities getDeviceCapabilities(UnsignedIntegerFourBytes instanceId) {
        return new DeviceCapabilities(new StorageMedium[]{StorageMedium.NETWORK});
    }

    @Override
    public TransportSettings getTransportSettings(UnsignedIntegerFourBytes instanceId) {
        return new TransportSettings(PlayMode.NORMAL);
    }

    @Override
    public void stop(UnsignedIntegerFourBytes instanceId) {
        player.stop();
    }

    @Override
    public void play(UnsignedIntegerFourBytes instanceId, String speed) {
        player.play();
    }

    @Override
    public void pause(UnsignedIntegerFourBytes instanceId) {
        player.pause();
    }

    @Override
    public void record(UnsignedIntegerFourBytes instanceId) throws AVTransportException {
        throw new AVTransportException(AVTransportErrorCode.TRANSITION_NOT_AVAILABLE, "record not supported");
    }

    @Override
    public void seek(UnsignedIntegerFourBytes instanceId, String unit, String target)
            throws AVTransportException {
        if ("REL_TIME".equalsIgnoreCase(unit) || "ABS_TIME".equalsIgnoreCase(unit)) {
            try {
                player.seekTo(ModelUtil.fromTimeString(target) * 1000L);
            } catch (RuntimeException e) {
                throw new AVTransportException(AVTransportErrorCode.SEEKMODE_NOT_SUPPORTED,
                        "bad time target: " + target);
            }
        } else if ("TRACK_NR".equalsIgnoreCase(unit)) {
            player.seekTo(0);
        } else {
            throw new AVTransportException(AVTransportErrorCode.SEEKMODE_NOT_SUPPORTED,
                    "unsupported seek mode: " + unit);
        }
    }

    @Override
    public void next(UnsignedIntegerFourBytes instanceId) {
        player.next();
    }

    @Override
    public void previous(UnsignedIntegerFourBytes instanceId) {
        player.seekTo(0);
    }

    @Override
    public void setPlayMode(UnsignedIntegerFourBytes instanceId, String newPlayMode) {
        // Normal playback only.
    }

    @Override
    public void setRecordQualityMode(UnsignedIntegerFourBytes instanceId, String newRecordQualityMode)
            throws AVTransportException {
        throw new AVTransportException(AVTransportErrorCode.TRANSITION_NOT_AVAILABLE, "record not supported");
    }

    @Override
    protected TransportAction[] getCurrentTransportActions(UnsignedIntegerFourBytes instanceId) {
        return new TransportAction[]{
                TransportAction.Play,
                TransportAction.Pause,
                TransportAction.Stop,
                TransportAction.Seek
        };
    }

    @Override
    public UnsignedIntegerFourBytes[] getCurrentInstanceIds() {
        return new UnsignedIntegerFourBytes[]{getDefaultInstanceID()};
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }
}
