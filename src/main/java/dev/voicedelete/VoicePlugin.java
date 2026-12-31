package dev.voicedelete;

import de.maxhenkel.voicechat.api.VoicechatConnection;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MicrophonePacketEvent;
import de.maxhenkel.voicechat.api.events.PlayerDisconnectedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStoppedEvent;
import de.maxhenkel.voicechat.api.opus.OpusDecoder;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Feeds microphone packets to speech recognition. Events come from different threads, hence synchronized. */
public final class VoicePlugin implements VoicechatPlugin {
	private final Map<UUID, OpusDecoder> decoders = new HashMap<>();

	@Override
	public String getPluginId() {
		return "voicedelete";
	}

	@Override
	public void registerEvents(EventRegistration registration) {
		registration.registerEvent(MicrophonePacketEvent.class, this::onMicrophone);
		registration.registerEvent(PlayerDisconnectedEvent.class, this::onDisconnected);
		registration.registerEvent(VoicechatServerStoppedEvent.class, e -> closeAll());
	}

	private synchronized void onMicrophone(MicrophonePacketEvent event) {
		Speech speech = VoiceDeleteMod.speech.getNow(null);
		VoicechatConnection sender = event.getSenderConnection();
		byte[] opus = event.getPacket().getOpusEncodedData();
		if (speech == null || sender == null || opus.length == 0) {
			return;
		}
		UUID id = sender.getPlayer().getUuid();
		// a packet still in flight after the disconnect event would reopen the decoder for good
		if (event.getVoicechat().getConnectionOf(id) == null) {
			return;
		}
		Speech.Spot spot = VoiceDeleteMod.spots.get(id);
		// decode before the null check: the Opus decoder needs every packet
		short[] pcm = decoders.computeIfAbsent(id, k -> event.getVoicechat().createDecoder()).decode(opus);
		if (spot != null) {
			speech.audio(spot, pcm);
		}
	}

	private synchronized void onDisconnected(PlayerDisconnectedEvent event) {
		OpusDecoder decoder = decoders.remove(event.getPlayerUuid());
		if (decoder != null) {
			decoder.close();
		}
		Speech speech = VoiceDeleteMod.speech.getNow(null);
		if (speech != null) {
			speech.forget(event.getPlayerUuid());
		}
	}

	private synchronized void closeAll() {
		decoders.values().forEach(OpusDecoder::close);
		decoders.clear();
	}
}
