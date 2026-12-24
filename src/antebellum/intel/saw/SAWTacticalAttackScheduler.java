package antebellum.intel.saw;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.util.IntervalUtil;

import antebellum.AntebellumModPlugin;

/**
 * While the Second AI War is active, each side starts one tactical attack on its own 60-day cooldown,
 * rolled within 20% each time. The two sides do not share a cooldown.
 * Invalid targets and targets that already have an attack are skipped.
 */
public class SAWTacticalAttackScheduler implements EveryFrameScript {

	public static final float INTERVAL_DAYS = 60f;

	protected IntervalUtil hegemonyInterval = SAWCooldown.startingInterval(INTERVAL_DAYS);
	protected IntervalUtil triTachyonInterval = SAWCooldown.startingInterval(INTERVAL_DAYS);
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
		adoptCurrentInterval();
		float days = Global.getSector().getClock().convertToDays(amount);
		tick(hegemonyInterval, days, Factions.HEGEMONY);
		tick(triTachyonInterval, days, Factions.TRITACHYON);
	}

	protected void tick(IntervalUtil interval, float days, String factionId) {
		if (interval == null) return;
		interval.advance(days);
		if (!interval.intervalElapsed()) return;
		startRandomAttack(factionId);
	}

	protected void startRandomAttack(String factionId) {
		List<Integer> open = new ArrayList<Integer>();
		for (int i = 0; i < SAWTacticalAttackTargets.targetCount(); i++) {
			if (!factionId.equals(SAWTacticalAttackTargets.PAIR_ATTACKERS[i])) continue;
			if (SAWTacticalAttackMission.isTargetActive(i)) continue;
			if (!SAWTacticalAttackTargets.resolve(i).ok) continue;
			open.add(Integer.valueOf(i));
		}
		if (open.isEmpty()) {
			AntebellumModPlugin.log.info("Antebellum: tactical-attack schedule skipped; no valid idle target for "
					+ factionId + ".");
			return;
		}
		int targetIndex = SAWTargetWeights.pickFrom(new Random(), open, SAWTacticalAttackTargets.WEIGHTS);
		String result = SAWTacticalAttackMission.spawn(targetIndex);
		AntebellumModPlugin.log.info("Antebellum: tactical-attack schedule target " + (targetIndex + 1) + ": " + result);
	}

	protected void adoptCurrentInterval() {
		if (!SAWCooldown.matches(hegemonyInterval, INTERVAL_DAYS)) {
			hegemonyInterval = SAWCooldown.startingInterval(INTERVAL_DAYS);
		}
		if (!SAWCooldown.matches(triTachyonInterval, INTERVAL_DAYS)) {
			triTachyonInterval = SAWCooldown.startingInterval(INTERVAL_DAYS);
		}
	}
}
