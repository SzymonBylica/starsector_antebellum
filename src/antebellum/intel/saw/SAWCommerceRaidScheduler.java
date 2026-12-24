package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, starts one Tri-Tachyon commerce raid about every 14 days.
 * A new raid is skipped when 5 raids are already active. Debug spawns may still raise the count to 10.
 */
public class SAWCommerceRaidScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 14f;

	protected IntervalUtil interval = new IntervalUtil(INTERVAL_DAYS, INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWCommerceRaidScheduler) {
				((SAWCommerceRaidScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWCommerceRaidScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWCommerceRaidScheduler.class);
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
		if (SAWCommerceRaidMission.activeCount() >= SAWCommerceRaidMission.SCHEDULER_MAX_ACTIVE) {
			AntebellumModPlugin.log.info("Antebellum: commerce-raid schedule skipped; 5 raids are already active.");
			return;
		}
		String result = SAWCommerceRaidMission.spawn("random");
		AntebellumModPlugin.log.info("Antebellum: commerce-raid schedule: " + result);
	}

	protected void adoptCurrentInterval() {
		if (interval == null) {
			interval = new IntervalUtil(INTERVAL_DAYS, INTERVAL_DAYS);
			return;
		}
		if (interval.getMaxInterval() != INTERVAL_DAYS) {
			interval.setInterval(INTERVAL_DAYS, INTERVAL_DAYS);
		}
	}
}
