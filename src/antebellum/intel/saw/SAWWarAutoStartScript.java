package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignClockAPI;

import antebellum.AnteIds;
import antebellum.AntebellumModPlugin;

/**
 * Starts the Second AI War at the beginning of March, cycle 189.
 * Debug can still start the war earlier. After the ending flag is set, this script does not start it again.
 */
public class SAWWarAutoStartScript implements EveryFrameScript {

	public static void ensure() {
		if (SecondAIWar.hasEnded() || SecondAIWar.isActive()) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWWarAutoStartScript && !script.isDone()) return;
		}
		Global.getSector().addScript(new SAWWarAutoStartScript());
		tryStart();
	}

	public static boolean dateReached() {
		CampaignClockAPI clock = Global.getSector().getClock();
		int cycle = clock.getCycle();
		if (cycle > AnteIds.WAR_AUTO_START_CYCLE) return true;
		return cycle == AnteIds.WAR_AUTO_START_CYCLE && clock.getMonth() >= AnteIds.WAR_AUTO_START_MONTH;
	}

	public static boolean tryStart() {
		if (SecondAIWar.hasEnded() || SecondAIWar.isActive()) return false;
		if (!dateReached()) return false;
		boolean started = SecondAIWar.start(null);
		if (started) {
			AntebellumModPlugin.log.info("Antebellum: Second AI War started automatically at "
					+ Global.getSector().getClock().getDateString());
		}
		return started;
	}

	@Override
	public boolean isDone() {
		return SecondAIWar.hasEnded() || SecondAIWar.isActive();
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (isDone()) return;
		tryStart();
	}
}
