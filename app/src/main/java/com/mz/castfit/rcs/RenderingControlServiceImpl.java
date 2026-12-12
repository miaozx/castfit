package com.mz.castfit.rcs;

import com.mz.castfit.PlayerController;

import org.jupnp.model.types.UnsignedIntegerFourBytes;
import org.jupnp.model.types.UnsignedIntegerTwoBytes;
import org.jupnp.support.model.Channel;
import org.jupnp.support.renderingcontrol.AbstractAudioRenderingControl;

/**
 * DLNA RenderingControl: volume + mute, mapped onto ExoPlayer.
 */
public class RenderingControlServiceImpl extends AbstractAudioRenderingControl {

    private final PlayerController player = PlayerController.get();

    @Override
    public boolean getMute(UnsignedIntegerFourBytes instanceId, String channelName) {
        return player.isMuted();
    }

    @Override
    public void setMute(UnsignedIntegerFourBytes instanceId, String channelName, boolean desiredMute) {
        player.setMuted(desiredMute);
    }

    @Override
    public UnsignedIntegerTwoBytes getVolume(UnsignedIntegerFourBytes instanceId, String channelName) {
        return new UnsignedIntegerTwoBytes(player.getVolumePercent());
    }

    @Override
    public void setVolume(UnsignedIntegerFourBytes instanceId, String channelName,
                          UnsignedIntegerTwoBytes desiredVolume) {
        player.setVolumePercent(desiredVolume.getValue());
    }

    @Override
    protected Channel[] getCurrentChannels() {
        return new Channel[]{Channel.Master};
    }

    @Override
    public UnsignedIntegerFourBytes[] getCurrentInstanceIds() {
        return new UnsignedIntegerFourBytes[]{getDefaultInstanceID()};
    }
}
