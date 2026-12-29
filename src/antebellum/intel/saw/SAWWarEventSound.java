package antebellum.intel.saw;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;

/**
 * Colony-threat alert for important Second AI War events.
 * The Raesvelg and Skathi invasion-start intels already use this sound.
 */
public class SAWWarEventSound {

	private SAWWarEventSound() {
	}

	public static String id() {
		return BaseIntelPlugin.getSoundColonyThreat();
	}

	public static void play() {
		if (Global.getSoundPlayer() == null) return;
		Global.getSoundPlayer().playUISound(id(), 1f, 1f);
	}
}
