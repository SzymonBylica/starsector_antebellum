package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, starts one Hegemony supply fleet about every 21 days.
 * A new fleet is skipped when 2 supply fleets are already active.
 */
public class SAWSupplyFleetScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 21f;

	protected IntervalUtil interval = new IntervalUtil(INTERVAL_DAYS, INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWSupplyFleetScheduler) return;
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
		float days = Global.getSector().getClock().convertToDays(amount);
		interval.advance(days);
		if (!interval.intervalElapsed()) return;
		if (SAWSupplyFleetMission.activeCount() >= SAWSupplyFleetMission.SCHEDULER_MAX_ACTIVE) {
			AntebellumModPlugin.log.info("Antebellum: supply-fleet schedule skipped; 2 supply fleets are already active.");
			return;
		}
		String result = SAWSupplyFleetMission.spawn("random");
		AntebellumModPlugin.log.info("Antebellum: supply-fleet schedule: " + result);
	}
}
