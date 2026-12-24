package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, starts one tactical attack on a 60-day cooldown,
 * rolled within 20% each time.
 * Invalid targets and targets that already have an attack are skipped.
 */
public class SAWTacticalAttackScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 60f;

	protected IntervalUtil interval = SAWCooldown.interval(INTERVAL_DAYS);
	protected boolean done;

	public static void ensure() {
		if (!SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWTacticalAttackScheduler) {
				((SAWTacticalAttackScheduler) script).adoptCurrentInterval();
				return;
			}
		}
		Global.getSector().addScript(new SAWTacticalAttackScheduler());
	}

	public static void clear() {
		Global.getSector().removeScriptsOfClass(SAWTacticalAttackScheduler.class);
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
		startRandomAttack();
	}

	protected void startRandomAttack() {
		List<Integer> open = new ArrayList<Integer>();
		for (int i = 0; i < SAWTacticalAttackTargets.targetCount(); i++) {
			if (SAWTacticalAttackMission.isTargetActive(i)) continue;
			if (!SAWTacticalAttackTargets.resolve(i).ok) continue;
			open.add(Integer.valueOf(i));
		}
		if (open.isEmpty()) {
			AntebellumModPlugin.log.info("Antebellum: tactical-attack schedule skipped; no valid idle target.");
			return;
		}
		int targetIndex = SAWTargetWeights.pickFrom(new Random(), open, SAWTacticalAttackTargets.WEIGHTS);
		String result = SAWTacticalAttackMission.spawn(targetIndex);
		AntebellumModPlugin.log.info("Antebellum: tactical-attack schedule target " + (targetIndex + 1) + ": " + result);
	}

	protected void adoptCurrentInterval() {
		interval = SAWCooldown.adopt(interval, INTERVAL_DAYS);
	}
}
