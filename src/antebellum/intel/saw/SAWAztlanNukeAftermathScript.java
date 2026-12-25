package antebellum.intel.saw;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;

/**
 * Waits for the vanilla planet-explosion animation to finish, then applies the
 * Chicomoztoc strike aftermath. Survives a save or a war-end abort of the strike.
 */
public class SAWAztlanNukeAftermathScript implements EveryFrameScript {

	protected boolean done;

	public static void ensure() {
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(SAWAztlanNukeEffects.MEM_DONE)) return;
		if (!Global.getSector().getMemoryWithoutUpdate().getBoolean(SAWAztlanNukeEffects.MEM_STARTED)) return;
		for (EveryFrameScript script : Global.getSector().getScripts()) {
			if (script instanceof SAWAztlanNukeAftermathScript && !script.isDone()) return;
		}
		Global.getSector().addScript(new SAWAztlanNukeAftermathScript());
	}

	@Override
	public boolean isDone() {
		return done;
	}

	@Override
	public boolean runWhilePaused() {
		return false;
	}

	@Override
	public void advance(float amount) {
		if (done) return;
		PlanetAPI planet = planet();
		if (planet != null) {
			SAWAztlanNukeEffects.replaceSindriaDescription(planet);
		}
		if (SAWAztlanNukeEffects.explosionRunning()) return;
		SAWAztlanNukeEffects.applyAftermath();
		done = true;
	}

	protected PlanetAPI planet() {
		SectorEntityToken token = Global.getSector().getEntityById(SAWAztlanNukeEffects.MARKET_CHICOMOZTOC);
		if (token instanceof PlanetAPI) return (PlanetAPI) token;
		return null;
	}
}
