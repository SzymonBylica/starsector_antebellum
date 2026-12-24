package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, starts one battle for both sides on a shared 20-day cooldown,
 * rolled within 20% each time. A spawn is skipped when every battle destination is busy.
 */
public class SAWBattleScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 20f;

	protected IntervalUtil interval = SAWCooldown.startingInterval(INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWBattleScheduler) {
				((SAWBattleScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWBattleScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWBattleScheduler.class);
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
		interval.advance(days);
		if (!interval.intervalElapsed()) return;
		if (SAWBattleMission.allDestinationsBusy()) {
			AntebellumModPlugin.log.info("Antebellum: battle schedule skipped; every destination is busy.");
			return;
		}
		String result = SAWBattleMission.spawn("random");
		AntebellumModPlugin.log.info("Antebellum: battle schedule: " + result);
	}

	protected void adoptCurrentInterval() {
		if (!SAWCooldown.matches(interval, INTERVAL_DAYS)) {
			interval = SAWCooldown.startingInterval(INTERVAL_DAYS);
		}
	}
}
