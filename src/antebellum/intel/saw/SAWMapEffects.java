package antebellum.intel.saw;

import antebellum.AntebellumModPlugin;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.intel.MessageIntel;
import com.fs.starfarer.api.impl.campaign.intel.events.sd.SDResolution;
import com.fs.starfarer.api.util.Misc;

/**
 * Applies Second AI War map changes at devastation thresholds.
 * Garnir at 100 and Hanan Pacha / Killa at 200 already change the map.
 * Qaras at 250 gets unrest and a stability penalty, and stays under its current owner.
 * Devastation 300 shows a placeholder dialog that Artemisia Sun is stepping down.
 * Later interest points stay presentation-only.
 */
public class SAWMapEffects {

	public static final String MEM_GARNIR_PIRATES = "$ante_garnir_pirate_flip_done";

	/** Primary entity / market id for Garnir (Corvus III-A). */
	public static final String MARKET_GARNIR = "corvus_IIIa";

	public static void applyThresholds(int progressBefore, int progressAfter) {
		if (progressBefore < SAWDevastationThresholds.PLAYTEST_GARNIR_PIRATE_FLIP
				&& progressAfter >= SAWDevastationThresholds.PLAYTEST_GARNIR_PIRATE_FLIP) {
			applyPlaytestGarnirPirateFlip();
		}
		if (progressBefore < SAWDevastationThresholds.PLAYTEST_HANAN_PACHA_PLANETKILLER
				&& progressAfter >= SAWDevastationThresholds.PLAYTEST_HANAN_PACHA_PLANETKILLER) {
			SAWYmaWarEffects.applyPlaytestHananPachaPlanetKiller();
		}
		if (progressBefore < SAWDevastationThresholds.QARAS_UNREST
				&& progressAfter >= SAWDevastationThresholds.QARAS_UNREST) {
			SAWQarasUnrestScript.applyFromThreshold();
		}
		if (progressBefore < SAWDevastationThresholds.SUN_STEPS_DOWN
				&& progressAfter >= SAWDevastationThresholds.SUN_STEPS_DOWN) {
			SAWSunStepsDownScript.applyFromThreshold();
		}
	}

	/** A save already past 300 still needs the Sun placeholder dialog if it has not been shown. */
	public static void ensureSunStepsDown(int progress) {
		if (progress >= SAWDevastationThresholds.SUN_STEPS_DOWN) {
			SAWSunStepsDownScript.applyFromThreshold();
		}
	}

	/** A save already past 250 still needs the Qaras unrest mark. */
	public static void ensureQarasUnrest(int progress) {
		if (progress >= SAWDevastationThresholds.QARAS_UNREST) {
			SAWQarasUnrestScript.applyFromThreshold();
		} else {
			SAWQarasUnrestScript.ensure();
		}
	}

	public static void applyPlaytestGarnirPirateFlip() {
		if (Global.getSector().getMemoryWithoutUpdate().getBoolean(MEM_GARNIR_PIRATES)) return;

		MarketAPI market = Global.getSector().getEconomy().getMarket(MARKET_GARNIR);
		if (market == null) {
			AntebellumModPlugin.log.warn("Antebellum: Garnir market " + MARKET_GARNIR + " not found for pirate flip");
			return;
		}

		SDResolution.changeFaction(market, Factions.PIRATES, null, 0);
		market.setFreePort(true);
		SectorEntityToken entity = market.getPrimaryEntity();
		if (entity != null) {
			entity.setFaction(Factions.PIRATES);
		}

		Global.getSector().getMemoryWithoutUpdate().set(MEM_GARNIR_PIRATES, true);

		MessageIntel intel = new MessageIntel();
		intel.addLine(
				"War chaos on the fringes: the independent miners of Garnir have been swept aside. "
						+ "Brigands now run the moon as a free port, much as they did in later cycles.",
				Misc.getNegativeHighlightColor(),
				new String[] {"Garnir", "free port"},
				Misc.getHighlightColor(),
				Global.getSector().getFaction(Factions.PIRATES).getColor());
		intel.setIcon(Global.getSettings().getSpriteName("events", "sd_devastation"));
		Global.getSector().getIntelManager().addIntel(intel);
	}
}