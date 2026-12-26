package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, starts one Hegemony anti-raider patrol on a 30-day cooldown,
 * rolled within 20% each time, after Hanan Pacha has been destroyed.
 * A new patrol is skipped when 5 patrols are already active. Debug spawns may still raise the count to 10.
 * New combat spawns pause while the temporary ceasefire flag is set; a patrol already under way continues.
 * {@code AnteWarPatrol} can still spawn a patrol before Hanan Pacha for testing.
 */
public class SAWAntiRaiderPatrolScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 30f;

	protected IntervalUtil interval = SAWCooldown.startingInterval(INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWAntiRaiderPatrolScheduler) {
				((SAWAntiRaiderPatrolScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWAntiRaiderPatrolScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWAntiRaiderPatrolScheduler.class);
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
		if (!SAWDevastationScore.hananDestroyed()) {
			AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol schedule skipped; Hanan Pacha has not happened.");
			return;
		}
		if (SAWAntiRaiderPatrolMission.activeCount() >= SAWAntiRaiderPatrolMission.SCHEDULER_MAX_ACTIVE) {
			AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol schedule skipped; 5 patrols are already active.");
			return;
		}
		String result = SAWAntiRaiderPatrolMission.spawn("random");
		AntebellumModPlugin.log.info("Antebellum: anti-raider-patrol schedule: " + result);
	}

	protected void adoptCurrentInterval() {
		if (!SAWCooldown.matches(interval, INTERVAL_DAYS)) {
			interval = SAWCooldown.startingInterval(INTERVAL_DAYS);
		}
	}
}
