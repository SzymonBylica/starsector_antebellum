package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, each side starts a supply fleet on its own cooldown.
 * The base cooldown is 21 days, rolled within 20% each time. A side skips a spawn when
 * 2 of its supply fleets are already active.
 */
public class SAWSupplyFleetScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 21f;

	protected IntervalUtil hegemonyInterval = SAWCooldown.interval(INTERVAL_DAYS);
	protected IntervalUtil triTachyonInterval = SAWCooldown.interval(INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWSupplyFleetScheduler) {
				((SAWSupplyFleetScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWSupplyFleetScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWSupplyFleetScheduler.class);
	}

	@Override
	public boolean isDone() {
		return done || !SecondAIWar.isActive();
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (isDone()) {
			done = true;
			return;
		}
		adoptCurrentInterval();
		float days = Global.getSector().getClock().convertToDays(amount);
		tick(hegemonyInterval, days, Factions.HEGEMONY, "hegemony");
		tick(triTachyonInterval, days, Factions.TRITACHYON, "tritachyon");
	}

	protected void adoptCurrentInterval() {
		hegemonyInterval = SAWCooldown.adopt(hegemonyInterval, INTERVAL_DAYS);
		triTachyonInterval = SAWCooldown.adopt(triTachyonInterval, INTERVAL_DAYS);
	}

	protected void tick(IntervalUtil interval, float days, String factionId, String token) {
		if (interval == null) return;
		interval.advance(days);
		if (!interval.intervalElapsed()) return;
		if (SAWSupplyFleetMission.activeCount(factionId) >= SAWSupplyFleetMission.SCHEDULER_MAX_ACTIVE) {
			AntebellumModPlugin.log.info("Antebellum: supply-fleet schedule skipped; 2 "
					+ factionId + " supply fleets are already active.");
			return;
		}
		String result = SAWSupplyFleetMission.spawn(token + " random");
		AntebellumModPlugin.log.info("Antebellum: supply-fleet schedule: " + result);
	}
}
