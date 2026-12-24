package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, starts one Tri-Tachyon commerce raid about every 30 days.
 * A new raid is skipped only when 3 raids are already active.
 */
public class SAWCommerceRaidScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 30f;

	protected IntervalUtil interval = new IntervalUtil(INTERVAL_DAYS, INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		if (Global.getSector().hasScript(SAWCommerceRaidScheduler.class)) return;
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
		if (SAWCommerceRaidMission.activeCount() >= SAWCommerceRaidMission.MAX_ACTIVE) {
			AntebellumModPlugin.log.info("Antebellum: commerce-raid schedule skipped; 3 raids are already active.");
			return;
		}
		String result = SAWCommerceRaidMission.spawn("random");
		AntebellumModPlugin.log.info("Antebellum: commerce-raid schedule: " + result);
	}
}
